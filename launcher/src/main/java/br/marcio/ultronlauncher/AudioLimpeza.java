package br.marcio.ultronlauncher;

/**
 * Item 15: limpeza de audio do mic ANTES do wake/STT. Java puro, 16 kHz
 * PCM16 mono (o formato que o WakeService ja captura).
 *
 * O que roda de verdade aqui (sem JNI): passa-alta 80 Hz (tira ronco/
 * vibracao), ganho adaptativo (AGC lento mirando RMS alvo, teto de ganho
 * p/ nao amplificar silencio) e limitador suave (tanh) no lugar do corte
 * duro do ganho fixo atual (x6 clipa em grito/jogo alto).
 *
 * RNNoise de verdade = JNI (lib nativa arm64 + modelo ~100 KB, 48 kHz
 * obrigatorio -> reamostrar 16->48->16). Interface plugavel abaixo;
 * viabilidade honesta nas notas (estudo-voz-local.md): CPU ok, custo e
 * build JNI + risco de artefato em voz. NAO ligar RNNoise antes de medir
 * AGC+VAD sozinhos no aparelho.
 */
public final class AudioLimpeza {
    /** Supressor de ruido plugavel (RNNoise/WebRTC NS via JNI no futuro). */
    public interface SupressorRuido {
        /** Processa no lugar; amostras float -1..1, 16 kHz. */
        void processar(float[] amostras);
    }

    private final float alvoRms;      // ex.: 0.08 (-22 dBFS)
    private final float ganhoMax;     // ex.: 12x
    private float ganho = 4f;
    private float hpAnteriorIn, hpAnteriorOut;
    private final SupressorRuido supressor; // pode ser null

    public AudioLimpeza() { this(0.08f, 12f, null); }

    public AudioLimpeza(float alvoRms, float ganhoMax, SupressorRuido s) {
        this.alvoRms = alvoRms; this.ganhoMax = ganhoMax; this.supressor = s;
    }

    public float ganhoAtual() { return ganho; }

    /** Processa um bloco PCM16 LE no lugar. Retorna RMS de entrada (0..1). */
    public double processar(byte[] pcm, int nBytes) {
        int n = nBytes / 2;
        if (n == 0) return 0;
        float[] x = new float[n];
        double soma = 0;
        for (int i = 0; i < n; i++) {
            int v = (pcm[2 * i] & 0xff) | (pcm[2 * i + 1] << 8);
            x[i] = v / 32768f;
            soma += (double) x[i] * x[i];
        }
        double rms = Math.sqrt(soma / n);

        // Passa-alta 1 polo ~80 Hz @16k: y = a*(y_ant + x - x_ant), a~0.97
        for (int i = 0; i < n; i++) {
            float y = 0.97f * (hpAnteriorOut + x[i] - hpAnteriorIn);
            hpAnteriorIn = x[i]; hpAnteriorOut = y; x[i] = y;
        }
        if (supressor != null) supressor.processar(x);

        // AGC: so adapta se ha sinal (rms > -50 dBFS); sobe devagar,
        // desce rapido (grito/jogo nao estoura o bloco seguinte).
        if (rms > 0.003) {
            float desejado = (float) Math.min(ganhoMax, alvoRms / rms);
            float taxa = desejado < ganho ? 0.5f : 0.05f;
            ganho += (desejado - ganho) * taxa;
        }
        for (int i = 0; i < n; i++) {
            float v = (float) Math.tanh(x[i] * ganho); // limitador suave
            int s = Math.round(v * 32767f);
            pcm[2 * i] = (byte) (s & 0xff);
            pcm[2 * i + 1] = (byte) ((s >> 8) & 0xff);
        }
        return rms;
    }
}
