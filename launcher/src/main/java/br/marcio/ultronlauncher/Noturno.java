package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Calendar;

/**
 * Modo noturno (item 19, ideia do TECHO5 sem trocar firmware):
 * no horario configurado a tela apaga de verdade p/ quem olha —
 * preto total + brilho da janela e do sistema em 0 (o que a ROM
 * permite sem root; painel dormindo de vez impediria acordar por
 * toque, que e requisito). Acorda por toque (relogio minimo ou
 * acordar de vez), presenca (se ligada), wake word e aviso/alarme.
 * Quarta tela (spacedesk) sempre vence: brilho 100% sem excecao.
 */
class Noturno {
    static final String TAG = "UltronNoturno";
    /** Overlay preto ativo agora (MainActivity mantem). */
    static volatile boolean ativo = false;
    /** Apagar agora manual, ate acordar por toque. */
    static volatile boolean manual = false;
    private static volatile long manualDesde = 0;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static boolean ligado(Context c) {
        return prefs(c).getBoolean("noturno_ligado", false);
    }

    static int inicioMin(Context c) {
        return prefs(c).getInt("noturno_inicio_min", 23 * 60);
    }

    static int fimMin(Context c) {
        return prefs(c).getInt("noturno_fim_min", 7 * 60);
    }

    static boolean relogioMinimo(Context c) {
        return prefs(c).getBoolean("noturno_relogio_minimo", true);
    }

    static String hhmm(int min) {
        return String.format("%02d:%02d", (min / 60) % 24, min % 60);
    }

    /** Dentro da janela noturna? Janela pode cruzar a meia-noite. */
    static boolean naJanela(Context c) {
        Calendar cal = Calendar.getInstance();
        int agora = cal.get(Calendar.HOUR_OF_DAY) * 60
                + cal.get(Calendar.MINUTE);
        int ini = inicioMin(c), fim = fimMin(c);
        if (ini == fim) return false;
        return ini < fim ? (agora >= ini && agora < fim)
                : (agora >= ini || agora < fim);
    }

    /** Deve estar apagada agora? */
    static boolean deveApagar(Context c) {
        if (Brilho.quartaTelaAtiva) return false; // 4a tela: 100% sempre
        if (manual) return true;
        if (!ligado(c)) return false;
        // item 28: apagar cedo se escuro+ausente (desligado por padrao)
        if (!naJanela(c)) return NoturnoInteligente.apagarCedoAgora(c);
        return System.currentTimeMillis()
                > prefs(c).getLong("noturno_soneca_ate", 0);
    }

    static void apagarAgora() {
        manual = true;
        manualDesde = System.currentTimeMillis();
        Log.i(TAG, "apagar agora (manual)");
    }

    /**
     * Acordar: sai do manual e, se estiver na janela, soneca o modo
     * noturno por alguns minutos (depois apaga de novo sozinho).
     */
    static void acordar(Context c, String motivo, int sonecaMin) {
        // item 28: no miolo da noite presenca nao acorda (wake/alarme/toque sim)
        if ("presenca".equals(motivo)
                && !NoturnoInteligente.presencaPodeAcordarAgora(c)) return;
        boolean estava = ativo || manual;
        manual = false;
        if (ligado(c) && naJanela(c) && sonecaMin > 0) {
            prefs(c).edit().putLong("noturno_soneca_ate",
                    System.currentTimeMillis() + sonecaMin * 60000L).apply();
        }
        if (estava) Log.i(TAG, "acordou: " + motivo
                + " (soneca " + sonecaMin + " min)");
    }

    static long manualDesde() { return manualDesde; }

    static String linhaInicial(Context c) {
        if (manual) return "\uD83C\uDF19 Noturno manual: toque p/ acordar";
        if (!ligado(c))
            return "\uD83C\uDF19 Noturno desligado (toque p/ configurar, segure p/ apagar agora)";
        return "\uD83C\uDF19 Noturno " + hhmm(inicioMin(c)) + "–"
                + hhmm(fimMin(c)) + (naJanela(c) ? " (na janela)" : "")
                + " (toque configura, segure apaga agora)";
    }
}
