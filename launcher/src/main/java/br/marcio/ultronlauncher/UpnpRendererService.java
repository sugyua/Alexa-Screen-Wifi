package br.marcio.ultronlauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Item 45 das 50 ideias (PROTOTIPO): a Echo vira caixa de som UPnP/DLNA
 * (MediaRenderer) na rede de casa — celular/PC com app compativel
 * (BubbleUPnP, VLC, Windows "Transmitir para dispositivo" em alguns
 * casos) manda audio e ela toca.
 *
 * Codigo 100% proprio, sem biblioteca: SSDP (descoberta) + HTTP/SOAP
 * minimo (AVTransport/RenderingControl/ConnectionManager). Nenhuma
 * licenca de terceiro envolvida. AirPlay NAO entra: protocolo fechado
 * da Apple; o caminho aberto (shairport-sync, MIT + nqptp GPL-2.0) e
 * binario nativo Linux, nao roda como app Android comum — estudo em
 * echo-android/multiroom-estudo.md.
 *
 * Limites honestos do prototipo: sem GENA/eventos (alguns controles
 * mostram estado atrasado), sem gapless, sem sincronia multiroom de
 * verdade (UPnP nao sincroniza relogios), so audio (MediaPlayer),
 * sem autenticacao — SO rede de casa, e so liga no toque do Marcio
 * (tela PC > LIGAR/DESLIGAR UPnP), nunca sozinho no boot.
 */
public class UpnpRendererService extends Service {
    static final String TAG = "UltronUpnp";
    private static volatile boolean ligado = false;
    private static volatile String tocando = "";

    private ExecutorService pool;
    private ServerSocket http;
    private MulticastSocket ssdp;
    private WifiManager.MulticastLock travaMulticast;
    private MediaPlayer tocador;
    private String uuid;
    private String ipLocal = "";
    private int portaHttp = 0;
    private volatile boolean rodando = false;
    private String uriAtual = "";

    static boolean estaLigado() { return ligado; }

    static String estadoTexto(Context c) {
        if (!ligado) {
            return "Desligado. Ligando, a Echo aparece como "
                    + "\"Ultron Echo\" nos apps UPnP/DLNA da rede de casa "
                    + "(BubbleUPnP, VLC). Sem AirPlay (protocolo fechado "
                    + "da Apple) e sem sincronia multiroom de verdade.";
        }
        return "Ligado: procure \"Ultron Echo\" no app UPnP/DLNA."
                + (tocando.isEmpty() ? "" : "\nTocando: " + tocando);
    }

    static void alternar(Context c) {
        Intent i = new Intent(c, UpnpRendererService.class);
        if (ligado) c.stopService(i);
        else if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(45, notificacao());
        if (!rodando) {
            rodando = true;
            ligado = true;
            pool = Executors.newCachedThreadPool();
            pool.execute(this::subir);
        }
        return START_NOT_STICKY; // nao religa sozinho apos queda
    }

    private Notification notificacao() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    "upnp", "Caixa de som UPnP", NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, PcActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "upnp")
                : new Notification.Builder(this);
        return b.setContentTitle("Caixa de som UPnP ligada")
                .setContentText("Echo visivel como \"Ultron Echo\" na rede de casa.")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void subir() {
        try {
            uuid = getSharedPreferences("ultron", MODE_PRIVATE)
                    .getString("upnp_uuid", "");
            if (uuid.isEmpty()) {
                uuid = UUID.randomUUID().toString();
                getSharedPreferences("ultron", MODE_PRIVATE).edit()
                        .putString("upnp_uuid", uuid).apply();
            }
            ipLocal = descobrirIpLocal();
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(WIFI_SERVICE);
            if (wm != null) {
                travaMulticast = wm.createMulticastLock("ultron-upnp");
                travaMulticast.setReferenceCounted(false);
                travaMulticast.acquire();
            }
            http = new ServerSocket(0);
            portaHttp = http.getLocalPort();
            pool.execute(this::aceitarHttp);
            pool.execute(this::ouvirSsdp);
            anunciarSsdp("ssdp:alive");
            Log.i(TAG, "renderer no ar http://" + ipLocal + ":" + portaHttp
                    + "/device.xml");
        } catch (Exception e) {
            Log.w(TAG, "subir renderer falhou", e);
            stopSelf();
        }
    }

    private String descobrirIpLocal() throws Exception {
        Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
        while (ifs.hasMoreElements()) {
            NetworkInterface ni = ifs.nextElement();
            if (!ni.isUp() || ni.isLoopback()) continue;
            Enumeration<InetAddress> addrs = ni.getInetAddresses();
            while (addrs.hasMoreElements()) {
                InetAddress a = addrs.nextElement();
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                    return a.getHostAddress();
                }
            }
        }
        return InetAddress.getLocalHost().getHostAddress();
    }

    private String base() { return "http://" + ipLocal + ":" + portaHttp; }

    // ---------------- SSDP (descoberta) ----------------

    private void ouvirSsdp() {
        try {
            ssdp = new MulticastSocket(1900);
            ssdp.setReuseAddress(true);
            ssdp.joinGroup(InetAddress.getByName("239.255.255.250"));
            byte[] buf = new byte[4096];
            while (rodando) {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                ssdp.receive(p);
                String msg = new String(p.getData(), 0, p.getLength(),
                        StandardCharsets.UTF_8);
                if (!msg.startsWith("M-SEARCH")) continue;
                String st = campo(msg, "ST:");
                if (st.contains("MediaRenderer") || st.contains("ssdp:all")
                        || st.contains("upnp:rootdevice")
                        || st.contains("AVTransport")) {
                    responderSsdp(p.getAddress(), p.getPort(),
                            st.contains("ssdp:all")
                                    ? "urn:schemas-upnp-org:device:MediaRenderer:1"
                                    : st.trim());
                }
            }
        } catch (Exception e) {
            if (rodando) Log.w(TAG, "ssdp caiu", e);
        }
    }

    private void responderSsdp(InetAddress destino, int porta, String st) {
        try {
            String resp = "HTTP/1.1 200 OK\r\n"
                    + "CACHE-CONTROL: max-age=1800\r\n"
                    + "EXT:\r\n"
                    + "LOCATION: " + base() + "/device.xml\r\n"
                    + "SERVER: Android/Ultron UPnP/1.0\r\n"
                    + "ST: " + st + "\r\n"
                    + "USN: uuid:" + uuid + "::" + st + "\r\n\r\n";
            byte[] b = resp.getBytes(StandardCharsets.UTF_8);
            ssdp.send(new DatagramPacket(b, b.length, destino, porta));
        } catch (Exception ignored) {}
    }

    private void anunciarSsdp(String nts) {
        try {
            String[] tipos = {"upnp:rootdevice",
                    "urn:schemas-upnp-org:device:MediaRenderer:1",
                    "urn:schemas-upnp-org:service:AVTransport:1",
                    "urn:schemas-upnp-org:service:RenderingControl:1",
                    "urn:schemas-upnp-org:service:ConnectionManager:1"};
            InetAddress grupo = InetAddress.getByName("239.255.255.250");
            try (MulticastSocket s = new MulticastSocket()) {
                for (String nt : tipos) {
                    String msg = "NOTIFY * HTTP/1.1\r\n"
                            + "HOST: 239.255.255.250:1900\r\n"
                            + "CACHE-CONTROL: max-age=1800\r\n"
                            + "LOCATION: " + base() + "/device.xml\r\n"
                            + "NT: " + nt + "\r\n"
                            + "NTS: " + nts + "\r\n"
                            + "SERVER: Android/Ultron UPnP/1.0\r\n"
                            + "USN: uuid:" + uuid + "::" + nt + "\r\n\r\n";
                    byte[] b = msg.getBytes(StandardCharsets.UTF_8);
                    s.send(new DatagramPacket(b, b.length, grupo, 1900));
                }
            }
        } catch (Exception ignored) {}
    }

    private static String campo(String msg, String nome) {
        for (String linha : msg.split("\r\n")) {
            if (linha.toUpperCase().startsWith(nome)) {
                return linha.substring(nome.length()).trim();
            }
        }
        return "";
    }

    // ---------------- HTTP + SOAP ----------------

    private void aceitarHttp() {
        while (rodando) {
            try {
                Socket s = http.accept();
                pool.execute(() -> atender(s));
            } catch (Exception e) {
                if (rodando) Log.w(TAG, "http accept", e);
                return;
            }
        }
    }

    private void atender(Socket s) {
        try (Socket socket = s) {
            socket.setSoTimeout(10000);
            BufferedReader in = new BufferedReader(new InputStreamReader(
                    socket.getInputStream(), StandardCharsets.UTF_8));
            String linha = in.readLine();
            if (linha == null) return;
            String[] partes = linha.split(" ");
            String metodo = partes.length > 0 ? partes[0] : "";
            String caminho = partes.length > 1 ? partes[1] : "/";
            int tamanho = 0;
            String soapAction = "";
            String h;
            while ((h = in.readLine()) != null && !h.isEmpty()) {
                String baixo = h.toLowerCase();
                if (baixo.startsWith("content-length:")) {
                    tamanho = Integer.parseInt(h.substring(15).trim());
                } else if (baixo.startsWith("soapaction:")) {
                    soapAction = h.substring(11).trim().replace("\"", "");
                }
            }
            StringBuilder corpo = new StringBuilder();
            char[] buf = new char[4096];
            int lidos = 0;
            while (lidos < tamanho) {
                int n = in.read(buf, 0, Math.min(buf.length, tamanho - lidos));
                if (n < 0) break;
                corpo.append(buf, 0, n);
                lidos += n;
            }
            String resposta;
            String tipo = "text/xml; charset=\"utf-8\"";
            if (caminho.startsWith("/device.xml")) {
                resposta = deviceXml();
            } else if (caminho.startsWith("/scpd/")) {
                resposta = scpdXml(caminho);
            } else if ("POST".equals(metodo) && caminho.startsWith("/control/")) {
                resposta = soap(caminho, soapAction, corpo.toString());
            } else {
                resposta = "<html><body>Ultron Echo (UPnP MediaRenderer)</body></html>";
                tipo = "text/html; charset=utf-8";
            }
            byte[] b = resposta.getBytes(StandardCharsets.UTF_8);
            OutputStream out = socket.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + tipo
                    + "\r\nContent-Length: " + b.length
                    + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write(b);
            out.flush();
        } catch (Exception e) {
            Log.w(TAG, "atender http", e);
        }
    }

    private String deviceXml() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion>"
                + "<device>"
                + "<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>"
                + "<friendlyName>Ultron Echo</friendlyName>"
                + "<manufacturer>Marcio Dutra</manufacturer>"
                + "<modelName>Echo Show 8 (athena) Ultron</modelName>"
                + "<UDN>uuid:" + uuid + "</UDN>"
                + "<serviceList>"
                + servico("AVTransport") + servico("RenderingControl")
                + servico("ConnectionManager")
                + "</serviceList></device></root>";
    }

    private String servico(String nome) {
        return "<service><serviceType>urn:schemas-upnp-org:service:"
                + nome + ":1</serviceType><serviceId>urn:upnp-org:serviceId:"
                + nome + "</serviceId><SCPDURL>/scpd/" + nome
                + ".xml</SCPDURL><controlURL>/control/" + nome
                + "</controlURL><eventSubURL>/event/" + nome
                + "</eventSubURL></service>";
    }

    /** SCPD minimo: acoes que o prototipo realmente atende. */
    private String scpdXml(String caminho) {
        String acoes;
        if (caminho.contains("AVTransport")) {
            acoes = acao("SetAVTransportURI", "InstanceID", "CurrentURI",
                    "CurrentURIMetaData")
                    + acao("Play", "InstanceID", "Speed")
                    + acao("Pause", "InstanceID") + acao("Stop", "InstanceID")
                    + acao("GetTransportInfo", "InstanceID")
                    + acao("GetPositionInfo", "InstanceID");
        } else if (caminho.contains("RenderingControl")) {
            acoes = acao("GetVolume", "InstanceID", "Channel")
                    + acao("SetVolume", "InstanceID", "Channel", "DesiredVolume")
                    + acao("GetMute", "InstanceID", "Channel")
                    + acao("SetMute", "InstanceID", "Channel", "DesiredMute");
        } else {
            acoes = acao("GetProtocolInfo") + acao("GetCurrentConnectionIDs");
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion>"
                + "<actionList>" + acoes + "</actionList>"
                + "<serviceStateTable/></scpd>";
    }

    private String acao(String nome, String... args) {
        StringBuilder sb = new StringBuilder("<action><name>")
                .append(nome).append("</name><argumentList>");
        for (String a : args) {
            sb.append("<argument><name>").append(a)
                    .append("</name><direction>in</direction>")
                    .append("<relatedStateVariable>").append(a)
                    .append("</relatedStateVariable></argument>");
        }
        return sb.append("</argumentList></action>").toString();
    }

    private String soap(String caminho, String soapAction, String corpo) {
        String servico = caminho.contains("RenderingControl")
                ? "RenderingControl"
                : caminho.contains("ConnectionManager")
                        ? "ConnectionManager" : "AVTransport";
        String acaoNome = soapAction.contains("#")
                ? soapAction.substring(soapAction.indexOf('#') + 1) : "";
        if (acaoNome.isEmpty()) {
            Matcher m = Pattern.compile("<(?:\\w+:)?(\\w+)\\s+xmlns")
                    .matcher(corpo);
            if (m.find()) acaoNome = m.group(1);
        }
        String dentro = "";
        try {
            switch (acaoNome) {
                case "SetAVTransportURI":
                    uriAtual = desescaparXml(extrair(corpo, "CurrentURI"));
                    preparar(uriAtual);
                    break;
                case "Play":
                    if (tocador != null) tocador.start();
                    break;
                case "Pause":
                    if (tocador != null && tocador.isPlaying()) tocador.pause();
                    break;
                case "Stop":
                    pararTocador();
                    tocando = "";
                    break;
                case "GetTransportInfo":
                    dentro = "<CurrentTransportState>"
                            + (tocador != null && tocador.isPlaying()
                                    ? "PLAYING" : "STOPPED")
                            + "</CurrentTransportState>"
                            + "<CurrentTransportStatus>OK</CurrentTransportStatus>"
                            + "<CurrentSpeed>1</CurrentSpeed>";
                    break;
                case "GetPositionInfo": {
                    int pos = tocador != null ? tocador.getCurrentPosition() / 1000 : 0;
                    int dur = tocador != null ? Math.max(0, tocador.getDuration() / 1000) : 0;
                    dentro = "<Track>1</Track><TrackDuration>" + tempo(dur)
                            + "</TrackDuration><TrackURI>" + escaparXml(uriAtual)
                            + "</TrackURI><RelTime>" + tempo(pos)
                            + "</RelTime><AbsTime>" + tempo(pos)
                            + "</AbsTime><RelCount>2147483647</RelCount>"
                            + "<AbsCount>2147483647</AbsCount>";
                    break;
                }
                case "GetVolume":
                    dentro = "<CurrentVolume>" + volumeAtual() + "</CurrentVolume>";
                    break;
                case "SetVolume":
                    definirVolume(extrair(corpo, "DesiredVolume"));
                    break;
                case "GetMute":
                    dentro = "<CurrentMute>0</CurrentMute>";
                    break;
                case "SetMute":
                    break; // prototipo: aceita e ignora
                case "GetProtocolInfo":
                    dentro = "<Source></Source><Sink>"
                            + "http-get:*:audio/mpeg:*,http-get:*:audio/mp4:*,"
                            + "http-get:*:audio/aac:*,http-get:*:audio/ogg:*,"
                            + "http-get:*:audio/wav:*,http-get:*:audio/flac:*"
                            + "</Sink>";
                    break;
                case "GetCurrentConnectionIDs":
                    dentro = "<ConnectionIDs>0</ConnectionIDs>";
                    break;
                default:
                    Log.i(TAG, "acao UPnP nao suportada: " + acaoNome);
                    break;
            }
        } catch (Exception e) {
            Log.w(TAG, "soap " + acaoNome, e);
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body><u:" + acaoNome + "Response xmlns:u=\""
                + "urn:schemas-upnp-org:service:" + servico + ":1\">"
                + dentro + "</u:" + acaoNome + "Response></s:Body></s:Envelope>";
    }

    private void preparar(String uri) throws Exception {
        pararTocador();
        if (uri == null || uri.isEmpty()) return;
        tocador = new MediaPlayer();
        tocador.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
        tocador.setDataSource(uri);
        tocador.setOnPreparedListener(mp -> {
            tocando = uri;
            Log.i(TAG, "preparado (aguardando Play): " + uri);
        });
        tocador.setOnCompletionListener(mp -> tocando = "");
        tocador.setOnErrorListener((mp, what, extra) -> {
            Log.w(TAG, "erro tocando what=" + what);
            tocando = "";
            return true;
        });
        tocador.prepareAsync();
    }

    private int volumeAtual() {
        AudioManager am = getSystemService(AudioManager.class);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (max <= 0) return 50;
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max;
    }

    private void definirVolume(String v) {
        try {
            int pct = Math.max(0, Math.min(100, Integer.parseInt(v.trim())));
            AudioManager am = getSystemService(AudioManager.class);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            am.setStreamVolume(AudioManager.STREAM_MUSIC,
                    Math.round(max * pct / 100f), 0);
        } catch (Exception ignored) {}
    }

    private static String tempo(int segundos) {
        return String.format(java.util.Locale.US, "%d:%02d:%02d",
                segundos / 3600, (segundos % 3600) / 60, segundos % 60);
    }

    private static String extrair(String xml, String tag) {
        Matcher m = Pattern.compile("<(?:\\w+:)?" + tag + ">(.*?)</(?:\\w+:)?"
                + tag + ">", Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    private static String desescaparXml(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&amp;", "&").trim();
    }

    private static String escaparXml(String s) {
        return s == null ? "" : s.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;");
    }

    private void pararTocador() {
        if (tocador != null) {
            try { tocador.stop(); } catch (Exception ignored) {}
            tocador.release();
            tocador = null;
        }
    }

    @Override public void onDestroy() {
        rodando = false;
        ligado = false;
        tocando = "";
        anunciarSsdp("ssdp:byebye");
        pararTocador();
        try { if (http != null) http.close(); } catch (Exception ignored) {}
        try { if (ssdp != null) ssdp.close(); } catch (Exception ignored) {}
        if (travaMulticast != null && travaMulticast.isHeld()) {
            travaMulticast.release();
        }
        if (pool != null) pool.shutdownNow();
        Log.i(TAG, "renderer desligado");
        super.onDestroy();
    }
}
