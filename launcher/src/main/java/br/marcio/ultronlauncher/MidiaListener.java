package br.marcio.ultronlauncher;

import android.content.ComponentName;
import android.graphics.Bitmap;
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
        // Spotify assumiu: radio para p/ nao brigarem
        if (tocando && Radio.tocando()) Radio.parar("midia assumiu (" + pacote + ")");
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
        }
        Log.i(TAG, "midia: " + pacote + " tocando=" + tocando
                + " '" + titulo + "' - " + artista + " capa=" + (capa != null));
    }

    private void limpar() {
        titulo = ""; artista = ""; album = ""; pacote = ""; capa = null; duracaoMs = 0;
        tocando = false; controle = null;
    }

    private static String nulo(String s) { return s == null ? "" : s; }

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
