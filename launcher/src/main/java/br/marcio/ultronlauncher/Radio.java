package br.marcio.ultronlauncher;

import android.content.Context;
import android.util.Log;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

/**
 * Radios web brasileiras (streams publicos, sem conta).
 * URLs testadas em 29/12/2026: todas responderam 200 audio/aac(p).
 * ExoPlayer porque o MediaPlayer desta ROM nao prepara stream ao vivo
 * (ficava idle p/ sempre, provado no logcat). Para sozinha se o
 * Spotify tocar; ao ligar, pausa o Spotify.
 */
public class Radio {
    static final String TAG = "UltronRadio";

    static final String[][] ESTACOES = {
            {"FM O Dia 99.7 · Rio", "https://wz7.servidoresbrasil.com:8274/stream"},
            {"JB FM 99.9 · Rio", "https://26573.live.streamtheworld.com/JBFMAAC.aac"},
            {"Super Rádio Tupi 96.5 · Rio", "https://8923.brasilstream.com.br/stream"},
            {"Mix FM 106.3 · SP", "https://playerservices.streamtheworld.com/api/livestream-redirect/MIXFM_SAOPAULOAAC.aac"},
            {"Kiss FM 92.5 · SP (rock)", "https://playerservices.streamtheworld.com/api/livestream-redirect/RADIO_KISSFM_ADP.aac"},
            {"89 FM · SP (rock)", "https://playerservices.streamtheworld.com/api/livestream-redirect/RADIO_89FM_ADP.aac"},
            {"Alpha FM 101.7 · SP", "https://playerservices.streamtheworld.com/api/livestream-redirect/RADIO_ALPHAFM_ADP.aac"},
            {"Nova Brasil FM · SP (MPB)", "https://playerservices.streamtheworld.com/api/livestream-redirect/NOVABRASIL_SPAAC.aac"},
            {"BandNews FM · notícias", "https://playerservices.streamtheworld.com/api/livestream-redirect/BANDNEWSFM_SPAAC.aac"},
            {"CBN · notícias", "https://playerservices.streamtheworld.com/api/livestream-redirect/CBN_SPAAC.aac"},
    };

    static volatile String estacao = "";
    static volatile String estado = "parada"; // parada|conectando|tocando|erro
    static volatile String erro = "";
    private static ExoPlayer player;

    static synchronized boolean tocando() {
        return "tocando".equals(estado) || "conectando".equals(estado);
    }

    static synchronized void tocar(Context ctx, String nome, String url) {
        pararInterno();
        if (MidiaListener.controle != null && MidiaListener.tocando) {
            try { MidiaListener.controle.getTransportControls().pause(); }
            catch (Exception ignored) {}
            Log.i(TAG, "pausou midia (" + MidiaListener.pacote + ") p/ radio assumir");
        }
        estacao = nome;
        estado = "conectando";
        erro = "";
        try {
            player = new ExoPlayer.Builder(ctx.getApplicationContext()).build();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true);
            player.setWakeMode(C.WAKE_MODE_NETWORK);
            player.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int s) {
                    if (s == Player.STATE_READY) {
                        estado = "tocando";
                        Log.i(TAG, "tocando: " + estacao);
                    } else if (s == Player.STATE_BUFFERING) {
                        Log.i(TAG, "buffering: " + estacao);
                    }
                }
                @Override public void onPlayerError(PlaybackException e) {
                    estado = "erro";
                    erro = e.getErrorCodeName();
                    Log.w(TAG, "erro na radio " + estacao + ": " + erro, e);
                }
            });
            player.setMediaItem(MediaItem.fromUri(url));
            player.prepare();
            player.play();
            Log.i(TAG, "conectando: " + nome + " " + url);
        } catch (Exception e) {
            estado = "erro";
            erro = String.valueOf(e.getMessage());
            Log.w(TAG, "falha ao abrir radio " + nome, e);
        }
    }

    static synchronized void parar(String motivo) {
        if (tocando()) Log.i(TAG, "parando radio (" + motivo + "): " + estacao);
        pararInterno();
        estacao = "";
        estado = "parada";
    }

    private static void pararInterno() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }
}
