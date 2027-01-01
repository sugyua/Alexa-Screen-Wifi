package br.marcio.ultronlauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Wake word "Ultron" offline com Vosk PT pequeno.
 *
 * "ultron" nao existe no vocabulario do modelo PT (nem do EN): testado
 * com voz sintetizada, ele transcreve "o trono" / "o outro" / "outro"
 * / "ultra" no inicio da frase. O gatilho e esse padrao no comeco da
 * fala. Sensibilidade: 0=estrita (sem "outro" sozinho), 1=normal,
 * 2=sensivel (padrao em qualquer posicao).
 *
 * Modelo (32 MB) baixa uma vez da fonte oficial, com SHA-256 conferido,
 * e fica no aparelho: depois disso funciona sem internet e sem PC.
 */
public class WakeService extends Service {
    static final String TAG = "UltronWake";
    static final String ACAO_LIGAR = "br.marcio.ultronlauncher.WAKE_LIGAR";
    static final String ACAO_DESLIGAR = "br.marcio.ultronlauncher.WAKE_DESLIGAR";
    static final String ACAO_PAUSAR = "br.marcio.ultronlauncher.WAKE_PAUSAR";
    static final String ACAO_RETOMAR = "br.marcio.ultronlauncher.WAKE_RETOMAR";
    private static final String URL_MODELO =
            "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip";
    private static final String SHA256_MODELO =
            "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7";
    private static final long COOLDOWN_MS = 6000;

    /** Estado p/ o launcher mostrar: desligado|baixando|preparando|escutando|pausado|erro */
    static volatile String estado = "desligado";
    static volatile int progressoDownload = -1;
    static volatile String ultimoTexto = "";
    static volatile String estadoDetalhe = "";
    /** Nivel do microfone (dBFS, RMS) p/ provar que o mic capta. */
    static volatile double nivelMicDb = -99;
    static volatile double picoMicDb = -99;
    /** Item 13: PC ouvindo junto (openWakeWord). Stream so p/ rede local. */
    static volatile boolean pcStreamAtivo = false;
    static volatile long pcUltimoPollOk = 0;
    private static final long RETOMAR_MS = 45000;

    static volatile Model modeloCompartilhado;

    // Mic unico + ring buffer pre-toque (01/01 06:04): o overlay NAO
    // abre um 2o AudioRecord (a rampa do HAL comia o comeco da fala:
    // mic "aberto" em 120ms, voz util so ~2s depois, verbo perdido).
    // O wake ja captura sem parar; guarda os ultimos 2s crus e, quando
    // o overlay assina, entrega pre-roll + frames vivos da mesma fonte.
    static volatile boolean micVivo = false;
    static volatile long ultimoFrameMs = 0;
    private static final byte[] anel = new byte[64000]; // 2s 16kHz mono PCM16
    private static int anelPos = 0;
    private static long anelTotal = 0;
    private static volatile java.util.concurrent.BlockingQueue<byte[]> filaOverlay;

    private static void anelGuardar(byte[] buf, int n) {
        synchronized (anel) {
            for (int i = 0; i < n; i++) {
                anel[anelPos] = buf[i];
                anelPos = (anelPos + 1) % anel.length;
            }
            anelTotal += n;
        }
    }
    /** Ultimos ms crus capturados, em ordem (pre-roll do overlay). */
    static byte[] preRoll(int ms) {
        int quer = Math.min(anel.length, ms * 32);
        synchronized (anel) {
            int tem = (int) Math.min(anelTotal, anel.length);
            int n = Math.min(quer, tem);
            byte[] out = new byte[n];
            int ini = (anelPos - n + anel.length) % anel.length;
            for (int i = 0; i < n; i++) out[i] = anel[(ini + i) % anel.length];
            return out;
        }
    }
    static java.util.concurrent.BlockingQueue<byte[]> assinarOverlay() {
        java.util.concurrent.BlockingQueue<byte[]> q =
                new java.util.concurrent.ArrayBlockingQueue<>(400);
        filaOverlay = q;
        return q;
    }
    static void desassinarOverlay(java.util.concurrent.BlockingQueue<byte[]> q) {
        if (filaOverlay == q) filaOverlay = null;
    }
    private Model modelo;
    private volatile boolean escutando = false;
    private AudioRecord gravadorMic;
    private Thread fioCaptura;
    private long ultimoGatilho = 0;
    private boolean pausado = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", MODE_PRIVATE);
    }

    static boolean ligado(Context c) {
        return prefs(c).getBoolean("wake_ligado", true);
    }

    static void iniciarSeLigado(Context c) {
        if (!ligado(c)) { estado = "desligado"; return; }
        Intent i = new Intent(c, WakeService.class).setAction(ACAO_LIGAR);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String acao = intent != null ? intent.getAction() : ACAO_LIGAR;
        if (ACAO_DESLIGAR.equals(acao)) {
            prefs(this).edit().putBoolean("wake_ligado", false).apply();
            pausado = false; pararEscuta();
            estado = "desligado";
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        prefs(this).edit().putBoolean("wake_ligado", true).apply();
        startForeground(7, notificacao());
        if (ACAO_PAUSAR.equals(acao)) {
            pausarComRetomada("tela de voz aberta (mic com ela)");
            return START_STICKY;
        }
        pausado = false;
        estadoDetalhe = "";
        handler.removeCallbacks(retomarAutomatico);
        preparar();
        return START_STICKY;
    }

    private Notification notificacao() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    "wake", "Ultron escutando", NotificationManager.IMPORTANCE_LOW));
        }
        Intent abrir = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, abrir,
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "wake")
                : new Notification.Builder(this);
        return b.setContentTitle("Ultron escutando")
                .setContentText("Fale \"Ultron\" para acordar. Toque para abrir.")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private File pastaModelo() {
        return new File(getFilesDir(), "vosk-model-small-pt-0.3");
    }

    private synchronized void preparar() {
        if (pausado) return;
        if (escutando) { estado = "escutando"; return; }
        new Thread(() -> {
            try {
                File pasta = pastaModelo();
                if (!new File(pasta, "final.mdl").exists()) {
                    estado = "baixando";
                    baixarModelo();
                }
                estado = "preparando";
                if (modelo == null) { modelo = modeloCompartilhado != null ? modeloCompartilhado : new Model(pasta.getAbsolutePath()); modeloCompartilhado = modelo; }
                handler.post(this::comecarEscuta);
            } catch (Exception e) {
                Log.e(TAG, "preparar falhou", e);
                estado = "erro";
                // tenta de novo em 1 min (Wi-Fi pode ter caido no download)
                handler.postDelayed(this::preparar, 60000);
            }
        }, "wake-preparar").start();
    }

    private void baixarModelo() throws Exception {
        File zip = new File(getCacheDir(), "modelo.zip");
        HttpURLConnection c = (HttpURLConnection) new URL(URL_MODELO).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        long total = c.getContentLengthLong();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = c.getInputStream();
             FileOutputStream out = new FileOutputStream(zip)) {
            byte[] buf = new byte[65536];
            long lido = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                md.update(buf, 0, n);
                lido += n;
                int pct = total > 0 ? (int) (lido * 100 / total) : -1;
                if (pct >= 0 && pct / 10 != progressoDownload / 10) {
                    Log.i(TAG, "baixando modelo de voz: " + pct + "%");
                }
                progressoDownload = pct;
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte bb : md.digest()) hex.append(String.format("%02x", bb));
        if (!SHA256_MODELO.equals(hex.toString())) {
            zip.delete();
            throw new IllegalStateException("hash do modelo nao confere: " + hex);
        }
        progressoDownload = -1;
        Log.i(TAG, "modelo baixado e hash conferido");
        // descompacta (sem zip-slip)
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = zis.getNextEntry()) != null) {
                File destino = new File(getFilesDir(), e.getName());
                if (!destino.getCanonicalPath().startsWith(
                        getFilesDir().getCanonicalPath())) continue;
                if (e.isDirectory()) { destino.mkdirs(); continue; }
                destino.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(destino)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) out.write(buf, 0, n);
                }
            }
        }
        zip.delete();
    }

    private synchronized void comecarEscuta() {
        if (escutando || pausado || modelo == null) return;
        escutando = true;
        fioCaptura = new Thread(this::capturar, "wake-captura");
        fioCaptura.start();
    }

    /**
     * Captura propria (nao SpeechService): mede RMS do mic p/ provar que
     * capta (mesmo com Spotify tocando) e aplica ganho antes do Vosk.
     */
    private void capturar() {
        Recognizer rec = null;
        try {
            rec = new Recognizer(modelo, 16000.0f);
            int minBuf = AudioRecord.getMinBufferSize(16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            gravadorMic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, 8000));
            if (gravadorMic.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("AudioRecord nao inicializou (mic ocupado/mudo?)");
            }
            gravadorMic.startRecording();
            micVivo = true;
            estado = "escutando";
            estadoDetalhe = "";
            Log.i(TAG, "escutando wake word (captura propria, RMS no log)");
            byte[] buf = new byte[1600]; // 50ms
            long ultimoLogRms = 0;
            double picoJanela = -99;
            while (escutando) {
                int n = gravadorMic.read(buf, 0, buf.length);
                if (n <= 0) continue;
                ultimoFrameMs = System.currentTimeMillis();
                anelGuardar(buf, n); // cru, antes do ganho
                java.util.concurrent.BlockingQueue<byte[]> q = filaOverlay;
                if (q != null) {
                    byte[] copia = java.util.Arrays.copyOf(buf, n);
                    if (!q.offer(copia)) { q.poll(); q.offer(copia); }
                }
                double soma = 0;
                int pico = 0;
                for (int i = 0; i + 1 < n; i += 2) {
                    int v = (buf[i] & 0xff) | (buf[i + 1] << 8);
                    soma += (double) v * v;
                    pico = Math.max(pico, Math.abs(v));
                }
                double rms = Math.sqrt(soma / (n / 2));
                nivelMicDb = rms > 0 ? 20 * Math.log10(rms / 32768.0) : -99;
                picoMicDb = pico > 0 ? 20 * Math.log10(pico / 32768.0) : -99;
                picoJanela = Math.max(picoJanela, picoMicDb);
                long agora = System.currentTimeMillis();
                if (agora - ultimoLogRms > 5000) {
                    ultimoLogRms = agora;
                    Log.i(TAG, "mic RMS=" + Math.round(nivelMicDb)
                            + "dB pico5s=" + Math.round(picoJanela) + "dB");
                    picoJanela = -99;
                }
                if (pausado) continue; // mic com o overlay: so drena
                aplicarGanho(buf, n);
                enviarMicPc(buf, n);
                if (rec.acceptWaveForm(buf, n)) {
                    conferir(rec.getResult(), false);
                } else {
                    conferir(rec.getPartialResult(), true);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "captura falhou", e);
            estado = "erro";
            estadoDetalhe = String.valueOf(e.getMessage());
            if (!pausado && ligado(this)) handler.postDelayed(this::preparar, 10000);
        } finally {
            escutando = false;
            micVivo = false;
            if (gravadorMic != null) {
                try { gravadorMic.stop(); } catch (Exception ignored) {}
                gravadorMic.release();
                gravadorMic = null;
            }
            if (rec != null) rec.close();
            nivelMicDb = -99;
        }
    }

    /** Ganho digital: voz longe/baixo vira audivel p/ o Vosk. */
    private void aplicarGanho(byte[] buf, int n) {
        int sens = prefs(this).getInt("wake_sensibilidade", 2);
        int ganho = sens == 2 ? 6 : sens == 1 ? 4 : 2; // mic dela e baixo (-67dB ambiente)
        if (ganho == 1) return;
        for (int i = 0; i + 1 < n; i += 2) {
            int v = ((buf[i] & 0xff) | (buf[i + 1] << 8)) * ganho;
            v = Math.max(-32768, Math.min(32767, v));
            buf[i] = (byte) (v & 0xff);
            buf[i + 1] = (byte) ((v >> 8) & 0xff);
        }
    }

    // ---------- item 13: PC ouvindo junto (openWakeWord) ----------
    // Padrao DESLIGADO: ele liga uma vez na config do PC; ai o mic
    // streama PCM 16kHz por TCP so p/ o PC na rede de casa, e a Echo
    // busca o wake detectado la. Vosk nela segue como base sem PC.
    // TCP (nao UDP): provado 29/12/2026 que UDP dela nao chega no PC
    // (firewall Avast), enquanto TCP na mesma rede funciona.
    private java.net.Socket socketPc;
    private java.io.OutputStream saidaPc;
    private java.net.InetAddress enderecoPc;
    private long ultimoEnvioLog = 0;

    static boolean pcOuveJunto(Context c) {
        return prefs(c).getBoolean("wake_pc", false);
    }

    private void enviarMicPc(byte[] buf, int n) {
        if (!pcOuveJunto(this)) {
            pcStreamAtivo = false;
            saidaPc = null;
            if (socketPc != null) {
                try { socketPc.close(); } catch (Exception ignored) { }
                socketPc = null;
            }
            return;
        }
        try {
            if (socketPc == null) {
                String pc = prefs(this).getString("pc_url", "");
                String host = new URL(pc).getHost();
                enderecoPc = java.net.InetAddress.getByName(host);
                if (!enderecoPc.isSiteLocalAddress()
                        && !enderecoPc.isLoopbackAddress()) {
                    Log.w(TAG, "wake PC recusado: endereco fora da rede local");
                    pcStreamAtivo = false;
                    return;
                }
                socketPc = new java.net.Socket();
                socketPc.setTcpNoDelay(true);
                socketPc.connect(new java.net.InetSocketAddress(
                        enderecoPc, 8791), 3000);
                saidaPc = socketPc.getOutputStream();
                Log.i(TAG, "wake PC: streamando mic TCP p/ " + host + ":8791");
                iniciarPollPc();
            }
            saidaPc.write(buf, 0, n);
            pcStreamAtivo = true;
        } catch (Exception e) {
            pcStreamAtivo = false;
            long agora = System.currentTimeMillis();
            if (agora - ultimoEnvioLog > 30000) {
                ultimoEnvioLog = agora;
                Log.w(TAG, "wake PC: envio falhou " + e.getMessage());
            }
            saidaPc = null;
            if (socketPc != null) {
                try { socketPc.close(); } catch (Exception ignored) { }
                socketPc = null;
            }
        }
    }

    private volatile boolean pollPcRodando = false;

    private void iniciarPollPc() {
        if (pollPcRodando) return;
        pollPcRodando = true;
        new Thread(() -> {
            while (pcOuveJunto(this) && ligado(this)) {
                try {
                    String pc = prefs(this).getString("pc_url", "");
                    HttpURLConnection c = (HttpURLConnection) new URL(
                            pc + "/api/wake/pendente").openConnection();
                    c.setConnectTimeout(2000);
                    c.setReadTimeout(2000);
                    if (c.getResponseCode() == 200) {
                        pcUltimoPollOk = System.currentTimeMillis();
                        java.io.ByteArrayOutputStream bos =
                                new java.io.ByteArrayOutputStream();
                        try (InputStream in = c.getInputStream()) {
                            byte[] b = new byte[1024]; int r;
                            while ((r = in.read(b)) > 0) bos.write(b, 0, r);
                        }
                        JSONObject o = new JSONObject(
                                bos.toString("UTF-8"));
                        if (o.optJSONArray("wakes") != null
                                && o.optJSONArray("wakes").length() > 0
                                && !pausado) {
                            long agora = System.currentTimeMillis();
                            if (agora - ultimoGatilho >= COOLDOWN_MS) {
                                ultimoGatilho = agora;
                                ultimoTexto = "Ultron (PC)";
                                Log.i(TAG, "WAKE detectado pelo PC: "
                                        + o.optJSONArray("wakes"));
                                handler.post(this::acordar);
                            }
                        }
                    }
                    c.disconnect();
                } catch (Exception ignored) {}
                try { Thread.sleep(1500); } catch (Exception ignored) {}
            }
            pollPcRodando = false;
            pcStreamAtivo = false;
        }, "wake-pc-poll").start();
    }

    private void pararEscuta() {
        // NAO para o AudioRecord: stop() neste HAL leva ~3s (medido
        // 01/01 05:49 e 05:54) e travava o mic do overlay. Pausado, o
        // loop so drena e descarta; overlay e do mesmo app e abre o
        // mic dele em paralelo. Desligar de vez: ACAO_DESLIGAR.
        if (!pausado) { escutando = false;
            final AudioRecord g = gravadorMic;
            if (g != null) new Thread(() -> {
                try { g.stop(); } catch (Exception ignored) {}
            }, "wake-solta-mic").start();
        }
    }

    // ---------- deteccao ----------

    static boolean ehWake(String texto, int sensibilidade) {
        if (texto == null) return false;
        String t = java.text.Normalizer.normalize(
                        texto.toLowerCase(Locale.ROOT).trim(),
                        java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^a-z ]", " ").replaceAll(" +", " ").trim();
        if (t.isEmpty()) return false;
        // variantes do que o Vosk ouve de "Ultron" (voz real dele inclusa:
        // detectou "outro" em 29/12 02:06). Acentos sao removidos antes.
        String[] padroes = sensibilidade == 0
                ? new String[]{"o trono", "o outro", "ultra", "ultron", "o tron"}
                : new String[]{"o trono", "trono", "o outro", "ultra", "ultron",
                        "o tron", "tron", "o trom", "trom", "utron", "u tron",
                        "o trun", "au tron", "eu tron", "outro", "outra", "o tronco",
                        "tronco", "au trom", "o tom",
                        // "Alexa" (decisao do Marcio): nao esta no vocabulario;
                        // o modelo tem alexandre/alexandra/alexandria
                        "alexa", "a alexa", "alexandre", "alexandra", "alex",
                        "a lexa", "aleksa", "a lex"};
        for (String p : padroes) {
            if (sensibilidade == 2) {
                if ((" " + t + " ").contains(" " + p + " ")) return true;
            } else if (t.equals(p) || t.startsWith(p + " ")) {
                return true;
            }
        }
        return false;
    }

    private void conferir(String json, boolean parcial) {
        try {
            JSONObject o = new JSONObject(json);
            String texto = o.optString(parcial ? "partial" : "text", "");
            if (!texto.isEmpty() && !texto.equals(ultimoTexto)) {
                ultimoTexto = texto;
                Log.i(TAG, (parcial ? "parcial: " : "final: ") + "\"" + texto + "\"");
            }
            int sens = prefs(this).getInt("wake_sensibilidade", 2);
            if (!ehWake(texto, sens)) return;
            long agora = System.currentTimeMillis();
            if (agora - ultimoGatilho < COOLDOWN_MS) return;
            ultimoGatilho = agora;
            Log.i(TAG, "WAKE detectado: \"" + texto + "\"");
            acordar();
        } catch (Exception ignored) {}
    }

    /** Pausa NUNCA invisivel: estado mostra o motivo e retoma sozinho. */
    private void pausarComRetomada(String motivo) {
        pausado = true;
        pararEscuta();
        estado = "pausado";
        estadoDetalhe = motivo;
        Log.i(TAG, "pausado: " + motivo + " (retoma em " + (RETOMAR_MS/1000) + "s)");
        handler.removeCallbacks(retomarAutomatico);
        handler.postDelayed(retomarAutomatico, RETOMAR_MS);
    }

    private final Runnable retomarAutomatico = () -> {
        if (pausado && ligado(this)) {
            Log.i(TAG, "retomando escuta sozinho apos pausa");
            pausado = false;
            estadoDetalhe = "";
            preparar();
        }
    };

    private void acordar() {
        pausarComRetomada("acordou, tela de voz com o mic");
        try {
            ToneGenerator tom = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
            tom.startTone(ToneGenerator.TONE_PROP_BEEP2, 250);
            handler.postDelayed(() -> tom.startTone(ToneGenerator.TONE_PROP_BEEP2, 250), 300);
            handler.postDelayed(tom::release, 900);
        } catch (Exception ignored) {}
        if (OverlayVozService.podeSobrepor(this)) {
            OverlayVozService.ativar(this); // bolinha sobre qualquer tela
        } else {
            Intent i = new Intent(this, OuvindoActivity.class);
            i.putExtra("ouvido", ultimoTexto);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
        }
    }

    @Override public void onDestroy() {
        pararEscuta();
        modelo = null; // modelo compartilhado com overlay: nao fecha
        super.onDestroy();
    }
}
