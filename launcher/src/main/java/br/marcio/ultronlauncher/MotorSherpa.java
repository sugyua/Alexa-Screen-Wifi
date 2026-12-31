package br.marcio.ultronlauncher;

import android.content.Context;
import android.util.Log;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import java.io.File;

/**
 * Item 3: motor TTS local sherpa-onnx + Piper pt_BR cadu-medium-int8.
 * AAR static-link 1.13.8 baixado no workflow (hash pinado), nunca no repo.
 * Modelo fora do APK: filesDir/tts/<modelo>/ ou externo
 * Android/data/<pkg>/files/tts/<modelo>/ (push via ADB).
 * Init preguicoso na 1a sintese; qualquer falha -> null -> fallback Gemini.
 */
public final class MotorSherpa implements TtsLocal.MotorTts {
    private static final String TAG = "UltronTtsLocal";
    private final Context ctx;
    private OfflineTts tts;
    private int taxa = 22050;
    private boolean falhou;

    public MotorSherpa(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    private File pasta() {
        File interna = TtsLocal.pastaModelo(ctx);
        if (modelo(interna) != null) return interna;
        File ext = ctx.getExternalFilesDir(null);
        if (ext != null) {
            File p = new File(ext, "tts/" + TtsLocal.MODELO_PADRAO);
            if (modelo(p) != null) return p;
        }
        return null;
    }

    private static File modelo(File pasta) {
        if (pasta == null || !pasta.isDirectory()) return null;
        String[] nomes = {"model.int8.onnx", "model.onnx",
                "pt_BR-cadu-medium.onnx"};
        for (String n : nomes) {
            File f = new File(pasta, n);
            if (f.exists() && f.length() > 1000000) return f;
        }
        return null;
    }

    @Override public boolean pronto() {
        return !falhou && pasta() != null;
    }

    @Override public int taxaHz() { return taxa; }

    private synchronized boolean iniciar() {
        if (tts != null) return true;
        if (falhou) return false;
        try {
            File pasta = pasta();
            if (pasta == null) { falhou = true; return false; }
            long t0 = System.currentTimeMillis();
            OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig(
                    modelo(pasta).getAbsolutePath(), "",
                    new File(pasta, "tokens.txt").getAbsolutePath(),
                    new File(pasta, "espeak-ng-data").getAbsolutePath(),
                    "", 0.667f, 0.8f, 1.0f);
            // configs Kotlin sao non-null: defaults vazios p/ os outros motores
            OfflineTtsModelConfig mc = new OfflineTtsModelConfig(
                    vits,
                    new OfflineTtsMatchaModelConfig("", "", "", "", "", "", 0f, 0f),
                    new OfflineTtsKokoroModelConfig("", "", "", "", "", "", "", 0f),
                    new OfflineTtsZipVoiceModelConfig("", "", "", "", "", "", 0f, 0f, 0f, 0f),
                    new OfflineTtsKittenModelConfig("", "", "", "", 0f),
                    new OfflineTtsPocketModelConfig("", "", "", "", "", "", "", 0),
                    new OfflineTtsSupertonicModelConfig("", "", "", "", "", "", ""),
                    2, false, "cpu");
            OfflineTtsConfig cfg = new OfflineTtsConfig(mc, "", "", 1, 0.2f);
            tts = new OfflineTts(null, cfg);
            Log.i(TAG, "sherpa pronto em " + (System.currentTimeMillis() - t0) + "ms");
            return true;
        } catch (Throwable e) {
            falhou = true;
            Log.w(TAG, "sherpa init falhou: " + e.getClass().getSimpleName()
                    + " " + e.getMessage());
            return false;
        }
    }

    @Override public synchronized byte[] sintetizar(String texto) {
        if (!iniciar()) return null;
        try {
            long t0 = System.currentTimeMillis();
            GeneratedAudio audio = tts.generate(texto, 0, 1.0f);
            taxa = audio.getSampleRate();
            float[] amostras = audio.getSamples();
            if (amostras == null || amostras.length == 0) return null;
            byte[] pcm = new byte[amostras.length * 2];
            for (int i = 0; i < amostras.length; i++) {
                float v = Math.max(-1f, Math.min(1f, amostras[i]));
                int s = Math.round(v * 32767f);
                pcm[i * 2] = (byte) (s & 0xff);
                pcm[i * 2 + 1] = (byte) ((s >> 8) & 0xff);
            }
            Log.i(TAG, "sherpa sintetizou " + amostras.length + " amostras em "
                    + (System.currentTimeMillis() - t0) + "ms");
            return pcm;
        } catch (Throwable e) {
            Log.w(TAG, "sherpa generate falhou: "
                    + e.getClass().getSimpleName());
            return null;
        }
    }
}
