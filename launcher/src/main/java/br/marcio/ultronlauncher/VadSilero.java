package br.marcio.ultronlauncher;

/**
 * Item 14: VAD antes do wake/STT — so processa fala, corta CPU e falso
 * positivo de jogo/TV. Java puro.
 *
 * Dois motores:
 *  - Energia (padrao, roda hoje): RMS + taxa de cruzamento por zero com
 *    piso de ruido adaptativo. Fraco contra jogo com voz, mas gratis.
 *  - Silero (plugavel): modelo silero_vad.onnx (643.854 bytes, HEAD
 *    conferido 30/12/2026 em k2-fsa/sherpa-onnx asr-models) via
 *    sherpa-onnx Vad ou onnxruntime. Interface MotorSilero recebe janelas
 *    de 512 amostras @16 kHz (32 ms, o tamanho que o Silero v5 espera) e
 *    devolve probabilidade de fala. Sem o AAR, cai no motor de energia.
 *
 * A maquina de estados (histerese) e a mesma p/ os dois: abre apos
 * N janelas de fala, fecha apos silencio sustentado, com pre-roll p/
 * nao cortar o comeco da palavra.
 */
public final class VadSilero {
    public interface MotorSilero {
        /** prob. de fala 0..1 p/ janela de 512 amostras float -1..1. */
        float probabilidade(float[] janela512);
    }

    public static final int JANELA = 512; // 32 ms @ 16 kHz

    private final MotorSilero silero; // null = energia
    private final float limiar;       // prob. minima (Silero) ex. 0.5
    private final int abrirApos;      // janelas seguidas de fala p/ abrir
    private final int fecharApos;     // janelas seguidas de silencio p/ fechar
    private double pisoRuido = 0.002; // RMS adaptativo (motor energia)
    private int seguidasFala, seguidasSilencio;
    private boolean falando;

    public VadSilero() { this(null, 0.5f, 2, 12); } // fecha apos ~384 ms

    public VadSilero(MotorSilero silero, float limiar,
                     int abrirApos, int fecharApos) {
        this.silero = silero; this.limiar = limiar;
        this.abrirApos = abrirApos; this.fecharApos = fecharApos;
    }

    public boolean falando() { return falando; }
    public boolean usandoSilero() { return silero != null; }

    /** Uma janela PCM16 LE (ideal 1024 bytes). True = fala (gate aberto). */
    public boolean processar(byte[] pcm, int nBytes) {
        int n = Math.min(nBytes / 2, JANELA);
        float[] x = new float[JANELA];
        double soma = 0; int cruzamentos = 0;
        for (int i = 0; i < n; i++) {
            int v = (pcm[2 * i] & 0xff) | (pcm[2 * i + 1] << 8);
            x[i] = v / 32768f;
            soma += (double) x[i] * x[i];
            if (i > 0 && (x[i] >= 0) != (x[i - 1] >= 0)) cruzamentos++;
        }
        boolean fala;
        if (silero != null) {
            fala = silero.probabilidade(x) >= limiar;
        } else {
            double rms = n > 0 ? Math.sqrt(soma / n) : 0;
            double zcr = n > 0 ? (double) cruzamentos / n : 0;
            // fala: bem acima do piso e sem ser ruido branco puro (zcr alto)
            fala = rms > Math.max(0.008, pisoRuido * 3.5) && zcr < 0.35;
            if (!fala) pisoRuido = pisoRuido * 0.98 + rms * 0.02;
        }
        if (fala) {
            seguidasSilencio = 0;
            if (++seguidasFala >= abrirApos) falando = true;
        } else {
            seguidasFala = 0;
            if (falando && ++seguidasSilencio >= fecharApos) {
                falando = false; seguidasSilencio = 0;
            }
        }
        return falando;
    }

    public void reiniciar() {
        falando = false; seguidasFala = 0; seguidasSilencio = 0;
    }
}
