package br.marcio.ultronlauncher;

/**
 * Item 13: STT hibrido — roteador de decisao (Java puro, testavel).
 * Nao transcreve: decide QUEM transcreve cada fala.
 *
 * Realidade do launcher hoje: Vosk PT pequeno ja roda no WakeService
 * (wake). O hibrido reusa esse modelo com gramatica fechada p/ comandos
 * (rapido, offline) e so escala quando precisa:
 *   1. VOSK_COMANDO  - gramatica de casa/timer/hora (Recognizer com
 *                      gramatica JSON: new Recognizer(modelo, 16000f, json))
 *   2. WYOMING_PC    - frase livre com PC ligado (faster-whisper no PC,
 *                      item 18): melhor qualidade, zero CPU na Echo
 *   3. GEMINI        - frase livre sem PC (nuvem, como hoje)
 *   4. WHISPER_LOCAL - NAO recomendado continuo na athena (ver notas):
 *                      so sob demanda, modelo tiny quantizado, frase curta
 *
 * Regra: comando reconhecido com confianca -> executa local (IntentCasa)
 * sem nuvem. Confianca baixa / frase fora da gramatica -> escala.
 */
public final class SttHibrido {
    private SttHibrido() {}

    public enum Rota { VOSK_COMANDO, WYOMING_PC, GEMINI, WHISPER_LOCAL }

    /** Gramatica fechada p/ o Recognizer do Vosk (comandos + [unk]). */
    public static final String GRAMATICA_VOSK =
            "[\"liga a luz do quarto\",\"desliga a luz do quarto\","
            + "\"liga a luz do banheiro\",\"desliga a luz do banheiro\","
            + "\"liga a luz da cozinha\",\"desliga a luz da cozinha\","
            + "\"liga o ar\",\"desliga o ar\",\"que horas sao\","
            + "\"timer\",\"para\",\"cancela\",\"ultron\",\"[unk]\"]";

    /**
     * @param transcricaoVosk texto do Vosk (pode ser null/vazio)
     * @param confianca       0..1 (result.confidence do Vosk; -1 = sem dado)
     * @param pcLigado        Wyoming alcancavel na LAN
     * @param temInternet     Gemini alcancavel
     * @param permitirWhisperLocal opt-in explicito (padrao: nao)
     */
    public static Rota decidir(String transcricaoVosk, double confianca,
                               boolean pcLigado, boolean temInternet,
                               boolean permitirWhisperLocal) {
        boolean comandoCasa = transcricaoVosk != null
                && IntentCasa.interpretar(transcricaoVosk) != null;
        if (comandoCasa && (confianca < 0 || confianca >= 0.6))
            return Rota.VOSK_COMANDO;
        if (pcLigado) return Rota.WYOMING_PC;
        if (temInternet) return Rota.GEMINI;
        if (permitirWhisperLocal) return Rota.WHISPER_LOCAL;
        // Sem PC/internet: o Vosk com gramatica e o que resta (mesmo fraco).
        return Rota.VOSK_COMANDO;
    }
}
