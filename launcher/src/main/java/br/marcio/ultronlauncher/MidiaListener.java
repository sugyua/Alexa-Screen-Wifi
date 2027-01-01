package br.marcio.ultronlauncher;

import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.List;

/**
 * Le a sessao de midia ativa (Spotify etc.) p/ capa do album na inicial.
 * Precisa de acesso a notificacoes (concedido via ADB na instalacao).
 */
public class MidiaListener extends NotificationListenerService {
    static final String TAG = "UltronMidia";
    static volatile String titulo = "", artista = "", album = "", pacote = "";
    static volatile long duracaoMs = 0, posicaoBaseMs = 0, posicaoEmMs = 0;
    static volatile float velocidade = 0f;
    static volatile Bitmap capa = null;
    static volatile boolean tocando = false;
    static volatile String fonte = "";
    private static volatile String buscaChave = "";
    private static Bitmap logoYt;
    static volatile MediaController controle = null;

    private MediaSessionManager gerenciador;
    private final MediaSessionManager.OnActiveSessionsChangedListener ouvinteSessoes =
            controllers -> registrar(controllers);

    @Override public void onListenerConnected() {
        Log.i(TAG, "listener conectado");
        gerenciador = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
        if (gerenciador != null) {
            ComponentName comp = new ComponentName(this, MidiaListener.class);
            gerenciador.addOnActiveSessionsChangedListener(ouvinteSessoes, comp);
            registrar(gerenciador.getActiveSessions(comp));
        }
    }

    @Override public void onListenerDisconnected() {
        Log.i(TAG, "listener desconectado");
        limpar();
    }

    private void registrar(List<MediaController> controllers) {
        if (controllers == null || controllers.isEmpty()) { limpar(); return; }
        // prefere quem esta tocando; senao a primeira
        MediaController escolhido = controllers.get(0);
        for (MediaController c : controllers) {
            PlaybackState e = c.getPlaybackState();
            if (e != null && e.getState() == PlaybackState.STATE_PLAYING) {
                escolhido = c; break;
            }
        }
        controle = escolhido;
        escolhido.registerCallback(new MediaController.Callback() {
            @Override public void onMetadataChanged(MediaMetadata m) { atualizar(); }
            @Override public void onPlaybackStateChanged(PlaybackState e) { atualizar(); }
            @Override public void onSessionDestroyed() { limpar(); }
        });
        atualizar();
    }

    private void atualizar() {
        MediaController c = controle;
        if (c == null) { limpar(); return; }
        pacote = c.getPackageName();
        PlaybackState e = c.getPlaybackState();
        tocando = e != null && e.getState() == PlaybackState.STATE_PLAYING;
        if (e != null) {
            posicaoBaseMs = e.getPosition();
            posicaoEmMs = android.os.SystemClock.elapsedRealtime();
            velocidade = e.getPlaybackSpeed();
        }
        MediaMetadata m = c.getMetadata();
        if (m != null) {
            titulo = nulo(m.getString(MediaMetadata.METADATA_KEY_TITLE));
            artista = nulo(m.getString(MediaMetadata.METADATA_KEY_ARTIST));
            album = nulo(m.getString(MediaMetadata.METADATA_KEY_ALBUM));
            duracaoMs = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
            Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null) b = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            capa = b;
            fonte = detectarFonte();
            if (capa == null) {
                String uri = nulo(m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI));
                if (uri.isEmpty()) uri = nulo(m.getString(MediaMetadata.METADATA_KEY_ART_URI));
                if (uri.isEmpty()) uri = nulo(m.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI));
                if (!uri.isEmpty()) baixarCapa(uri);
                else if ("YouTube".equals(fonte)) buscarThumbYoutube();
            }
        }
        Log.i(TAG, "midia: " + pacote + "/" + fonte + " tocando=" + tocando
                + " '" + titulo + "' - " + artista + " capa=" + (capa != null));
    }

    private void limpar() {
        titulo = ""; artista = ""; album = ""; pacote = ""; fonte = ""; capa = null; duracaoMs = 0; buscaChave = "";
        tocando = false; controle = null;
    }

    private static String nulo(String s) { return s == null ? "" : s; }


    /** De onde vem o som: pacote da sessao; Bluetooth do PC sem album
     *  = video (YouTube no navegador), com album = Spotify/musica. */
    private String detectarFonte() {
        String p = pacote.toLowerCase(java.util.Locale.ROOT);
        if (p.contains("youtube")) return "YouTube";
        if (p.contains("spotify")) return "Spotify";
        if (p.equals("com.android.bluetooth"))
            return album.isEmpty() && !titulo.isEmpty() ? "YouTube" : "Bluetooth";
        if (p.contains("chrome") || p.contains("browser") || p.contains("firefox")
                || p.contains("mozilla")) return "YouTube";
        return "";
    }

    private void baixarCapa(String uri) {
        final String chave = pacote + "|" + titulo;
        if (chave.equals(buscaChave)) return;
        buscaChave = chave;
        new Thread(() -> {
            Bitmap b = baixarImagem(uri);
            if (b != null && chave.equals(pacote + "|" + titulo)) {
                capa = b; Log.i(TAG, "capa via URI ok");
            } else if ("YouTube".equals(fonte)) { buscaChave = ""; buscarThumbYoutube(); }
        }).start();
    }

    /** Sem capa na sessao (Bluetooth nao manda): acha o video pelo
     *  titulo+canal na busca publica do YouTube e baixa a thumbnail. */
    private void buscarThumbYoutube() {
        final String chave = pacote + "|" + titulo;
        if (titulo.isEmpty() || chave.equals(buscaChave)) return;
        buscaChave = chave;
        final String busca = titulo + " " + artista;
        new Thread(() -> {
            try {
                String url = "https://www.youtube.com/results?search_query="
                        + java.net.URLEncoder.encode(busca, "UTF-8");
                String html = baixarTexto(url);
                String id = primeiroVideoId(html);
                Log.i(TAG, "thumb youtube busca='" + busca + "' id=" + id);
                if (id != null) {
                    Bitmap b = baixarImagem("https://i.ytimg.com/vi/" + id + "/hqdefault.jpg");
                    if (b != null && chave.equals(pacote + "|" + titulo)) capa = b;
                }
            } catch (Exception e) { Log.i(TAG, "thumb youtube falhou: " + e); }
        }).start();
    }

    private static String primeiroVideoId(String html) {
        if (html == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"videoRenderer\":\\{\"videoId\":\"([A-Za-z0-9_-]{11})\"")
                .matcher(html);
        if (m.find()) return m.group(1);
        m = java.util.regex.Pattern.compile("\"videoId\":\"([A-Za-z0-9_-]{11})\"").matcher(html);
        return m.find() ? m.group(1) : null;
    }

    private static java.net.HttpURLConnection abrir(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                new java.net.URL(url).openConnection();
        c.setConnectTimeout(6000); c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent",
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120 Safari/537.36");
        c.setRequestProperty("Accept-Language", "pt-BR");
        return c;
    }
    private static String baixarTexto(String url) throws Exception {
        try (java.io.InputStream in = abrir(url).getInputStream();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0 && out.size() < 3000000) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }
    private static Bitmap baixarImagem(String url) {
        try (java.io.InputStream in = abrir(url).getInputStream()) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) { Log.i(TAG, "baixar imagem falhou: " + e); return null; }
    }

    /** Capa de verdade; se nao achou e e YouTube, logo desenhada. */
    static Bitmap capaOuLogo() {
        if (capa != null) return capa;
        if (!"YouTube".equals(fonte)) return null;
        if (logoYt == null) {
            Bitmap b = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.drawColor(Color.BLACK);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.parseColor("#FF0000"));
            cv.drawRoundRect(new RectF(90, 150, 390, 330), 42, 42, p);
            p.setColor(Color.WHITE);
            Path tri = new Path();
            tri.moveTo(215, 195); tri.lineTo(215, 285); tri.lineTo(295, 240); tri.close();
            cv.drawPath(tri, p);
            p.setTextSize(44); p.setTextAlign(Paint.Align.CENTER);
            p.setFakeBoldText(true);
            cv.drawText("YouTube", 240, 405, p);
            logoYt = b;
        }
        return logoYt;
    }

    static long posicaoMs() {
        long pos = posicaoBaseMs;
        if (tocando && velocidade > 0) {
            pos += (long) ((android.os.SystemClock.elapsedRealtime() - posicaoEmMs) * velocidade);
        }
        return duracaoMs > 0 ? Math.min(pos, duracaoMs) : Math.max(0, pos);
    }

    static void playPause() {
        MediaController c = controle;
        if (c == null) return;
        if (tocando) c.getTransportControls().pause();
        else c.getTransportControls().play();
    }
    static void proxima() {
        if (controle != null) controle.getTransportControls().skipToNext();
    }
    static void anterior() {
        if (controle != null) controle.getTransportControls().skipToPrevious();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {}
    @Override public void onNotificationRemoved(StatusBarNotification sbn) {}
}
