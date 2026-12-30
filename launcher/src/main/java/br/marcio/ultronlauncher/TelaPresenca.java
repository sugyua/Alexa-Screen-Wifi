package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Item 29 - Tela segue presenca/luz do quarto.
 * A presenca ja escurecia apos 5 min sem ninguem (fator 0.2). Agora a luz
 * entra na conta, com histerese de tempo p/ nao piscar com gato/sombra:
 *  - presente -> fator 1 (brilho segue o sensor ALS)
 *  - ausente 5 min -> 0.2 (escurecida, ainda legivel de longe)
 *  - ausente 15 min E quarto escuro (lux<=3) -> 0.05 (quase apagada)
 *  - quarto claro sem ninguem nao apaga de vez (alguem pode voltar)
 * Quarta tela: fator ignorado, 100% sem excecao (Brilho garante).
 * Noturno manda mais que isto (preto total). Logica pura em fator().
 */
final class TelaPresenca {
    private TelaPresenca() {}
    static final long ESCURECER_MS = 5L * 60 * 1000;
    static final long QUASE_APAGAR_MS = 15L * 60 * 1000;
    static final double LUX_ESCURO = 3.0;
    static final float FATOR_PRESENTE = 1f;
    static final float FATOR_AUSENTE = 0.2f;
    static final float FATOR_QUASE_APAGADA = 0.05f;

    static float fator(boolean ligado, boolean presencaConhecida,
                       long ultimaPresencaMs, long ligadaEmMs,
                       long agoraMs, double lux) {
        if (!ligado || !presencaConhecida) return FATOR_PRESENTE;
        long referencia = Math.max(ultimaPresencaMs, ligadaEmMs);
        if (referencia <= 0) return FATOR_PRESENTE;
        long ausenteMs = agoraMs - referencia;
        if (ausenteMs < ESCURECER_MS) return FATOR_PRESENTE;
        if (ausenteMs >= QUASE_APAGAR_MS && lux >= 0 && lux <= LUX_ESCURO)
            return FATOR_QUASE_APAGADA;
        return FATOR_AUSENTE;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }
    /** Padrao ligado: so age se a presenca (camera) estiver ligada. */
    static boolean ligado(Context c) {
        return prefs(c).getBoolean("tela_presenca_ligado", true);
    }
    static float fatorAgora(Context c, long ligadaEmMs) {
        return fator(ligado(c), PresencaService.ligada(c),
                PresencaService.ultimaPresencaMs, ligadaEmMs,
                System.currentTimeMillis(), Brilho.luxAtual);
    }
}
