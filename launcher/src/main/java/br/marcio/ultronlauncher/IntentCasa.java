package br.marcio.ultronlauncher;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Item 17: intent deterministico local da casa (regex PT), ANTES do Gemini.
 * Java puro (sem Android) p/ teste seco. So interpreta; quem executa e
 * IntentCasaExecutor. Retorna null = nao e comando de casa conhecido ->
 * cai pro fluxo normal (Gemini). Nunca chuta: frase ambigua = null.
 *
 * Comodos = os de LampadasTuya.COMODOS (quarto/banheiro/cozinha).
 * Ar = ArLg (ligar/desligar/temperatura/modo).
 */
public final class IntentCasa {
    private IntentCasa() {}

    public enum Acao {
        LUZ_LIGAR, LUZ_DESLIGAR, LUZ_BRILHO, LUZ_COR, LUZ_BRANCO, LUZ_ESTADO,
        AR_LIGAR, AR_DESLIGAR, AR_TEMPERATURA, AR_MODO, AR_ESTADO,
        TUDO_DESLIGAR
    }

    public static final class Intent {
        public final Acao acao;
        public final String comodo;   // quarto|banheiro|cozinha|null (ar/tudo)
        public final int valor;       // brilho % | temperatura | matiz graus | -1
        public final String texto;    // modo do ar / nome da cor | null
        public final String fraseOriginal;

        Intent(Acao a, String c, int v, String t, String f) {
            acao = a; comodo = c; valor = v; texto = t; fraseOriginal = f;
        }
        @Override public String toString() {
            return acao + " comodo=" + comodo + " valor=" + valor
                    + " texto=" + texto;
        }
    }

    /** minusculas, sem acento, pontuacao fora, espacos colapsados. */
    public static String normalizar(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT),
                Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^a-z0-9% ]", " ").replaceAll(" +", " ").trim();
    }

    private static final String COMODO = "(quarto|banheiro|cozinha)";
    private static final String LUZ = "(luz|lampada|lampadas|luzes)";
    private static final String AR = "(ar condicionado|ar|clima|climatizador)";

    // Padroes em ordem: mais especifico primeiro. Grupo 1 = comodo quando houver.
    private static final Pattern P_TUDO = Pattern.compile(
            "^(desliga|apaga|desligar|apagar) (tudo|todas as luzes|a casa)$");
    private static final Pattern P_LUZ_BRILHO = Pattern.compile(
            "^(?:coloca|poe|ajusta|deixa|muda)? ?(?:o )?brilho (?:da |do )?" + LUZ
            + "? ?(?:do |da |de )?" + COMODO + "? ?(?:em |para |pra )?(\\d{1,3}) ?(?:%|por cento)?$");
    private static final Pattern P_LUZ_BRILHO2 = Pattern.compile(
            "^" + LUZ + " (?:do |da )?" + COMODO + " (?:em |para |pra )?(\\d{1,3}) ?(?:%|por cento)$");
    private static final Pattern P_LUZ_COR = Pattern.compile(
            "^(?:coloca|poe|deixa|muda) (?:a )?" + LUZ + " (?:do |da )?" + COMODO
            + " (?:em |de |na cor )?(vermelho|vermelha|azul|verde|amarelo|amarela|rosa|roxo|roxa|laranja|ciano|magenta|branco|branca|quente|frio|fria)$");
    private static final Pattern P_LUZ_ONOFF = Pattern.compile(
            "^(liga|ligar|acende|acender|desliga|desligar|apaga|apagar) (?:a |o )?" + LUZ
            + " (?:do |da |de )?" + COMODO + "$");
    private static final Pattern P_LUZ_ONOFF2 = Pattern.compile(
            "^" + LUZ + " (?:do |da )?" + COMODO + " (liga|ligar|acende|desliga|desligar|apaga)$");
    private static final Pattern P_LUZ_ESTADO = Pattern.compile(
            "^(?:a )?" + LUZ + " (?:do |da )?" + COMODO
            + " (?:ta|esta|ficou) (?:ligada|acesa|desligada|apagada)\\??$");
    private static final Pattern P_AR_TEMP = Pattern.compile(
            "^(?:coloca|poe|ajusta|deixa|muda)? ?(?:o )?" + AR
            + " (?:em |para |pra )?(\\d{2}) ?(?:graus|°|c)?$");
    private static final Pattern P_AR_TEMP2 = Pattern.compile(
            "^(?:temperatura (?:do )?" + AR + " )?(?:em |para |pra )?(\\d{2}) graus$");
    private static final Pattern P_AR_MODO = Pattern.compile(
            "^(?:coloca|poe|muda|deixa)? ?(?:o )?" + AR
            + " (?:no |em |para |pra )?(?:modo )?(gelado|frio|refrigeracao|ventilar|ventilador|seco|desumidificar|aquecer|quente|automatico|auto)$");
    private static final Pattern P_AR_ONOFF = Pattern.compile(
            "^(liga|ligar|desliga|desligar) (?:o )?" + AR + "$");
    private static final Pattern P_AR_ESTADO = Pattern.compile(
            "^(?:como (?:ta|esta) (?:o )?" + AR + "|(?:o )?" + AR
            + " (?:ta|esta) (?:ligado|desligado))\\??$");

    /** Matiz HSV (graus) das cores faladas; -1 = branco/temperatura. */
    static int matiz(String cor) {
        switch (cor) {
            case "vermelho": case "vermelha": return 0;
            case "laranja": return 30;
            case "amarelo": case "amarela": return 60;
            case "verde": return 120;
            case "ciano": return 180;
            case "azul": return 240;
            case "roxo": case "roxa": case "magenta": return 300;
            case "rosa": return 330;
            default: return -1; // branco/quente/frio -> branco()
        }
    }

    /** Modo falado -> modo LG esperado por ArLg.modo (conferir no aparelho). */
    static String modoLg(String falado) {
        switch (falado) {
            case "gelado": case "frio": case "refrigeracao": return "COOL";
            case "ventilar": case "ventilador": return "FAN";
            case "seco": case "desumidificar": return "AIR_DRY"; // ArLg.modoPt
            case "aquecer": case "quente": return "HEAT";
            default: return "AUTO";
        }
    }

    private static boolean ehLigar(String verbo) {
        return verbo.startsWith("liga") || verbo.startsWith("acende");
    }

    public static Intent interpretar(String frase) {
        String m = normalizar(frase);
        if (m.isEmpty()) return null;
        Matcher x;
        if (P_TUDO.matcher(m).matches())
            return new Intent(Acao.TUDO_DESLIGAR, null, -1, null, frase);
        if ((x = P_LUZ_BRILHO.matcher(m)).matches()
                || (x = P_LUZ_BRILHO2.matcher(m)).matches()) {
            // grupos variam entre os dois padroes: ultimo grupo numerico/comodo
            String comodo = null; int pct = -1;
            for (int i = 1; i <= x.groupCount(); i++) {
                String g = x.group(i);
                if (g == null) continue;
                if (g.matches("\\d{1,3}")) pct = Integer.parseInt(g);
                else if (g.equals("quarto") || g.equals("banheiro")
                        || g.equals("cozinha")) comodo = g;
            }
            if (comodo == null || pct < 0 || pct > 100) return null;
            return new Intent(Acao.LUZ_BRILHO, comodo, pct, null, frase);
        }
        if ((x = P_LUZ_COR.matcher(m)).matches()) {
            String comodo = x.group(2), cor = x.group(3);
            int h = matiz(cor);
            if (h < 0) return new Intent(Acao.LUZ_BRANCO, comodo, -1, cor, frase);
            return new Intent(Acao.LUZ_COR, comodo, h, cor, frase);
        }
        if ((x = P_LUZ_ONOFF.matcher(m)).matches())
            return new Intent(ehLigar(x.group(1)) ? Acao.LUZ_LIGAR
                    : Acao.LUZ_DESLIGAR, x.group(3), -1, null, frase);
        if ((x = P_LUZ_ONOFF2.matcher(m)).matches())
            return new Intent(ehLigar(x.group(3)) ? Acao.LUZ_LIGAR
                    : Acao.LUZ_DESLIGAR, x.group(2), -1, null, frase);
        if ((x = P_LUZ_ESTADO.matcher(m)).matches())
            return new Intent(Acao.LUZ_ESTADO, x.group(2), -1, null, frase);
        if ((x = P_AR_TEMP.matcher(m)).matches()
                || (x = P_AR_TEMP2.matcher(m)).matches()) {
            int g = -1;
            for (int i = 1; i <= x.groupCount(); i++) {
                String s = x.group(i);
                if (s != null && s.matches("\\d{2}")) g = Integer.parseInt(s);
            }
            if (g < 16 || g > 30) return null; // fora da faixa do ar: nao chuta
            return new Intent(Acao.AR_TEMPERATURA, null, g, null, frase);
        }
        if ((x = P_AR_MODO.matcher(m)).matches())
            return new Intent(Acao.AR_MODO, null, -1, modoLg(x.group(2)), frase);
        if ((x = P_AR_ONOFF.matcher(m)).matches())
            return new Intent(ehLigar(x.group(1)) ? Acao.AR_LIGAR
                    : Acao.AR_DESLIGAR, null, -1, null, frase);
        if (P_AR_ESTADO.matcher(m).matches())
            return new Intent(Acao.AR_ESTADO, null, -1, null, frase);
        return null;
    }
}
