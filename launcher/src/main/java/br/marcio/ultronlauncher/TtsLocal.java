package br.marcio.ultronlauncher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Item 3: TTS local sherpa-onnx + Piper pt_BR (reserva offline).
 * Tamanhos conferidos por HEAD em 30/12/2026 (k2-fsa/sherpa-onnx,
 * release tts-models):
 *   vits-piper-pt_BR-dii-high.tar.bz2        67.238.016 bytes (~64 MiB)
 *   vits-piper-pt_BR-faber-medium.tar.bz2    67.183.065 bytes (~64 MiB)
 *   vits-piper-pt_BR-cadu-medium-int8.tar.bz2 21.135.464 bytes (~20 MiB)
 * Recomendado p/ athena: cadu-medium-int8 (masculina, 1/3 do tamanho);
 * dii-high se quiser voz feminina e sobrar espaco. Taxa: 22050 Hz.
 *
 * O que este modulo faz de verdade: download sob demanda (nunca no boot,
 * so quando pedirem), cache de frases prontas (item 16), reproducao PCM
 * e fallback p/ CerebroGemini.falar. O motor de sintese e plugavel
 * (MotorTts) porque o sherpa-onnx entra como AAR nativo — sem o AAR no
 * build, nao ha como compilar contra ele; ver receita em
 * echo-android/estudo-voz-local.md (AAR + OfflineTts + extrair tar.bz2
 * no PC ou commons-compress). Sem motor/modelo: falar() cai no Gemini.
 */
public final class TtsLocal {
    private static final String TAG = "UltronTtsLocal";

    public static final String MODELO_PADRAO = "vits-piper-pt_BR-cadu-medium-int8";
    public static final long TAMANHO_PADRAO = 21135464L;
    private static final String BASE =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/";

    /** Motor de sintese (sherpa-onnx OfflineTts quando o AAR entrar). */
    public interface MotorTts {
        /** PCM16 mono; taxa em taxaHz(). Null = falhou. */
        byte[] sintetizar(String texto);
        int taxaHz();
        boolean pronto();
    }

    private static MotorTts motor;
    public static void registrarMotor(MotorTts m) { motor = m; }

    private TtsLocal() {}

    public static File pastaModelo(Context ctx) {
        return new File(ctx.getFilesDir(), "tts/" + MODELO_PADRAO);
    }

    public static boolean modeloBaixado(Context ctx) {
        File p = pastaModelo(ctx);
        return new File(p, "model.onnx").exists()
                || new File(p, "model.int8.onnx").exists();
    }

    public interface Progresso { void pct(int pct); }

    /**
     * Baixa o .tar.bz2 p/ cache (sob demanda, com progresso). NAO extrai:
     * Android nao tem bzip2 na stdlib — extracao via commons-compress no
     * build ou no PC + push (receita nas notas). Retorna o arquivo ou null.
     */
    public static File baixarModelo(Context ctx, Progresso prog) {
        File destino = new File(ctx.getCacheDir(), MODELO_PADRAO + ".tar.bz2");
        if (destino.exists() && destino.length() == TAMANHO_PADRAO)
            return destino;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + MODELO_PADRAO + ".tar.bz2")
                    .openConnection();
            c.setConnectTimeout(10000); c.setReadTimeout(60000);
            c.setInstanceFollowRedirects(true);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream();
                 FileOutputStream out = new FileOutputStream(destino)) {
                byte[] buf = new byte[65536]; long total = 0; int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n); total += n;
                    if (prog != null && TAMANHO_PADRAO > 0)
                        prog.pct((int) (total * 100 / TAMANHO_PADRAO));
                }
            }
            if (destino.length() != TAMANHO_PADRAO) {
                Log.w(TAG, "tamanho nao confere: " + destino.length());
                destino.delete();
                return null;
            }
            return destino;
        } catch (Exception e) {
            Log.w(TAG, "download falhou: " + e.getClass().getSimpleName());
            return null;
        } finally { if (c != null) c.disconnect(); }
    }

    /** Toca PCM16 mono bloqueante (mesmo padrao do CerebroGemini.falar). */
    public static boolean tocarPcm(byte[] pcm, int taxa) {
        if (pcm == null || pcm.length == 0) return false;
        AudioTrack trilha = null;
        try {
            trilha = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(taxa)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(pcm.length, 4096))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            trilha.write(pcm, 0, pcm.length);
            trilha.play();
            Thread.sleep(pcm.length * 1000L / (taxa * 2) + 300);
            return true;
        } catch (Exception e) {
            return false;
        } finally { if (trilha != null) trilha.release(); }
    }

    /**
     * Fala: frase pronta em cache -> motor local -> Gemini (fallback).
     * Bloqueante; chamar fora da thread principal.
     */
    public static boolean falar(Context ctx, String texto) {
        if (texto == null || texto.trim().isEmpty()) return false;
        if (tocarFrasePronta(ctx, texto)) return true;
        if (motor != null && motor.pronto()) {
            byte[] pcm = motor.sintetizar(texto);
            if (pcm != null) {
                salvarFrasePronta(ctx, texto, pcm, motor.taxaHz());
                return tocarPcm(pcm, motor.taxaHz());
            }
        }
        return CerebroGemini.falar(ctx, texto); // fallback nuvem (como hoje)
    }

    // ---------- cache de frases prontas (item 16): WAV PCM16 ----------
    private static File arquivoFrase(Context ctx, String texto) {
        File dir = new File(ctx.getFilesDir(), "frases");
        dir.mkdirs();
        return new File(dir, FrasesProntas.arquivoCache(texto));
    }

    public static boolean tocarFrasePronta(Context ctx, String texto) {
        File f = arquivoFrase(ctx, texto);
        if (!f.exists() || f.length() <= 44) return false;
        try (InputStream in = new FileInputStream(f)) {
            byte[] wav = new byte[(int) f.length()];
            int lidos = 0;
            while (lidos < wav.length) {
                int n = in.read(wav, lidos, wav.length - lidos);
                if (n < 0) break; lidos += n;
            }
            int taxa = (wav[24] & 0xff) | ((wav[25] & 0xff) << 8)
                    | ((wav[26] & 0xff) << 16) | ((wav[27] & 0xff) << 24);
            byte[] pcm = new byte[lidos - 44];
            System.arraycopy(wav, 44, pcm, 0, pcm.length);
            return tocarPcm(pcm, taxa > 0 ? taxa : 22050);
        } catch (Exception e) { return false; }
    }

    static void salvarFrasePronta(Context ctx, String texto,
                                  byte[] pcm, int taxa) {
        try (FileOutputStream out =
                     new FileOutputStream(arquivoFrase(ctx, texto))) {
            out.write(cabecalhoWav(pcm.length, taxa));
            out.write(pcm);
        } catch (Exception ignored) {}
    }

    static byte[] cabecalhoWav(int bytesPcm, int taxa) {
        byte[] h = new byte[44];
        System.arraycopy("RIFF".getBytes(), 0, h, 0, 4);
        put32(h, 4, 36 + bytesPcm);
        System.arraycopy("WAVEfmt ".getBytes(), 0, h, 8, 8);
        put32(h, 16, 16); put16(h, 20, 1); put16(h, 22, 1);
        put32(h, 24, taxa); put32(h, 28, taxa * 2);
        put16(h, 32, 2); put16(h, 34, 16);
        System.arraycopy("data".getBytes(), 0, h, 36, 4);
        put32(h, 40, bytesPcm);
        return h;
    }

    private static void put32(byte[] b, int o, int v) {
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8);
        b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24);
    }
    private static void put16(byte[] b, int o, int v) {
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8);
    }
}
