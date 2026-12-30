package br.marcio.ultronlauncher;

import android.content.Context;

/**
 * Item 17 (execucao): liga IntentCasa nas APIs que ja existem
 * (LampadasTuya / ArLg, mesmo pacote). Bloqueante (rede local/cloud LG):
 * chamar fora da thread principal. Retorna texto curto p/ falar/mostrar,
 * ou null se a frase nao era comando de casa (-> Gemini).
 *
 * Integracao (1 linha, onde hoje chama CerebroGemini.perguntar):
 *   String r = IntentCasaExecutor.tentar(ctx, transcricao);
 *   if (r != null) { falar(r); return; }
 */
public final class IntentCasaExecutor {
    private IntentCasaExecutor() {}

    public static String tentar(Context ctx, String frase) {
        IntentCasa.Intent i = IntentCasa.interpretar(frase);
        if (i == null) return null;
        return executar(ctx, i);
    }

    public static String executar(Context ctx, IntentCasa.Intent i) {
        switch (i.acao) {
            case LUZ_LIGAR:    return LampadasTuya.ligar(ctx, i.comodo, true);
            case LUZ_DESLIGAR: return LampadasTuya.ligar(ctx, i.comodo, false);
            case LUZ_BRILHO:   return LampadasTuya.brilho(ctx, i.comodo, i.valor);
            case LUZ_COR:      return LampadasTuya.corMatiz(ctx, i.comodo, i.valor);
            case LUZ_BRANCO:   return LampadasTuya.branco(ctx, i.comodo);
            case LUZ_ESTADO:   return LampadasTuya.estado(ctx, i.comodo);
            case AR_LIGAR:       return ArLg.ligar(ctx);
            case AR_DESLIGAR:    return ArLg.desligar(ctx);
            case AR_TEMPERATURA: return ArLg.temperatura(ctx, i.valor);
            case AR_MODO:        return ArLg.modo(ctx, i.texto);
            case AR_ESTADO:      return ArLg.estado(ctx);
            case TUDO_DESLIGAR: {
                StringBuilder sb = new StringBuilder();
                for (String c : LampadasTuya.COMODOS) {
                    if (LampadasTuya.configurada(ctx, c))
                        sb.append(LampadasTuya.ligar(ctx, c, false)).append(' ');
                }
                sb.append(ArLg.desligar(ctx));
                return sb.toString().trim();
            }
            default: return null;
        }
    }
}
