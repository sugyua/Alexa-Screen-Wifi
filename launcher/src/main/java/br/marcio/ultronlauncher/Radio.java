package br.marcio.ultronlauncher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.PowerManager;
import android.util.Log;

/**
 * Radios web brasileiras (streams publicos, sem conta).
 * URLs testadas em 29/12/2026: todas responderam 200 audio/aac(p).
 * Toca na propria Echo (MediaPlayer); para sozinha se o Spotify tocar.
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
    private static MediaPlayer player;
    private static AudioFocusRequest foco;

    static synchronized boolean tocando() {
        return "tocando".equals(estado) || "conectando".equals(estado);
    }

    static synchronized void tocar(Context ctx, String nome, String url) {
        pararInterno("troca de estacao");
        // radio assume: pausa o Spotify/midia p/ nao brigarem
        if (MidiaListener.controle != null && MidiaListener.tocando) {
            try { MidiaListener.controle.getTransportControls().pause(); }
            catch (Exception ignored) {}
            Log.i(TAG, "pausou midia (" + MidiaListener.pacote + ") p/ radio assumir");
        }
        estacao = nome;
        estado = "conectando";
        erro = "";
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                foco = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .build();
                am.requestAudioFocus(foco);
            }
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            player.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK);
            player.setDataSource(url);
            player.setOnPreparedListener(mp -> {
                estado = "tocando";
                mp.start();
                Log.i(TAG, "tocando: " + estacao);
            });
            player.setOnErrorListener((mp, what, extra) -> {
                estado = "erro";
                erro = "erro " + what + "/" + extra;
                Log.w(TAG, "erro na radio " + estacao + ": " + erro);
                return true;
            });
            player.prepareAsync();
            Log.i(TAG, "conectando: " + nome + " " + url);
        } catch (Exception e) {
            estado = "erro";
            erro = String.valueOf(e.getMessage());
            Log.w(TAG, "falha ao abrir radio " + nome, e);
        }
    }

    static synchronized void parar(String motivo) {
        if (tocando()) Log.i(TAG, "parando radio (" + motivo + "): " + estacao);
        pararInterno(motivo);
        estacao = "";
        estado = "parada";
    }

    private static void pararInterno(String motivo) {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }
}
