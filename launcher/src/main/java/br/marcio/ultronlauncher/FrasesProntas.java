package br.marcio.ultronlauncher;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Calendar;

/**
 * Item 16: respostas fixas pre-renderizadas (clipes), estilo echo-home:
 * "ok", hora, timer etc. tocam na hora, offline, sem sintetizar.
 * Java puro: catalogo + texto + nome de arquivo do cache. Quem gera/
 * toca o clipe e TtsLocal.tocarFrasePronta (cache em filesDir/frases).
 *
 * Clipes gerados 1x (na 1a vez que a frase e pedida, com o motor local
 * ou Gemini) e reusados p/ sempre. Hora/minuto: clipes por numero
 * (0-59) montados em sequencia evitam 1.440 arquivos — ver textoHora().
 */
public final class FrasesProntas {
    private FrasesProntas() {}

    /** Frases fixas do dia a dia (chave -> texto falado). */
    public static final String[][] FIXAS = {
        {"ok", "Pronto."},
        {"entendido", "Entendido."},
        {"nao-entendi", "Nao entendi. Repete pra mim?"},
        {"sem-internet", "Estou sem internet agora."},
        {"pc-desligado", "O PC esta desligado."},
        {"timer-acabou", "O tempo acabou."},
        {"bom-dia", "Bom dia, Marcio."},
        {"boa-noite", "Boa noite, Marcio."},
        {"luz-ligada", "Luz ligada."},
        {"luz-desligada", "Luz desligada."},
        {"ar-ligado", "Ar ligado."},
        {"ar-desligado", "Ar desligado."},
        {"ouvindo", "Pode falar."},
        {"um-momento", "Um momento."},
    };

    public static String texto(String chave) {
        for (String[] f : FIXAS) if (f[0].equals(chave)) return f[1];
        return null;
    }

    /** "Sao 14 horas e 32 minutos." (texto p/ sintetizar/montar clipes). */
    public static String textoHora(Calendar c) {
        int h = c.get(Calendar.HOUR_OF_DAY), m = c.get(Calendar.MINUTE);
        StringBuilder sb = new StringBuilder("Sao ").append(h)
                .append(h == 1 ? " hora" : " horas");
        if (m > 0) sb.append(" e ").append(m)
                .append(m == 1 ? " minuto" : " minutos");
        return sb.append('.').toString();
    }

    public static String textoTimerRestante(long segundos) {
        if (segundos <= 0) return texto("timer-acabou");
        long min = segundos / 60, seg = segundos % 60;
        if (min == 0) return "Faltam " + seg + " segundos.";
        if (seg == 0) return "Faltam " + min + (min == 1 ? " minuto." : " minutos.");
        return "Faltam " + min + " minutos e " + seg + " segundos.";
    }

    /** Nome estavel do clipe em cache p/ qualquer texto (sha1 curto). */
    public static String arquivoCache(String texto) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1")
                    .digest(texto.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("frase-");
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i]));
            return sb.append(".wav").toString();
        } catch (Exception e) {
            return "frase-" + Math.abs(texto.hashCode()) + ".wav";
        }
    }
}
