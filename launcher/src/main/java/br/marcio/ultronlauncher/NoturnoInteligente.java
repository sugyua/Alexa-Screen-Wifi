package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;

/**
 * Item 28 - Horario ativo/noturno inteligente (desligado por padrao;
 * sem ele o Noturno atual segue identico).
 * Ligado: (a) apaga um pouco antes da janela se o quarto ja esta escuro
 * (lux baixo) E sem presenca ha 20 min - dormiu mais cedo, tela apaga;
 * (b) no miolo da noite (padrao 00h-06h) presenca NAO acorda: so wake
 * word, alarme/aviso ou toque (relogio minimo -> acordar). Gato passando
 * nao acende a tela de madrugada.
 * Quarta tela sempre vence (quem garante e Noturno.deveApagar).
 * Logica pura em deveApagarCedo()/presencaPodeAcordar().
 */
final class NoturnoInteligente {
    private NoturnoInteligente() {}
    static final double LUX_ESCURO = 3.0;
    static final long AUSENCIA_CEDO_MS = 20L * 60 * 1000;
    static final int ANTECIPA_MAX_MIN = 90;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }
    static boolean ligado(Context c) {
        return prefs(c).getBoolean("noturno_inteligente", false);
    }
    static int mioloInicioMin(Context c) {
        return prefs(c).getInt("noturno_miolo_inicio_min", 0);
    }
    static int mioloFimMin(Context c) {
        return prefs(c).getInt("noturno_miolo_fim_min", 6 * 60);
    }

    static boolean naJanela(int agoraMin, int ini, int fim) {
        if (ini == fim) return false;
        return ini < fim ? (agoraMin >= ini && agoraMin < fim)
                : (agoraMin >= ini || agoraMin < fim);
    }

    /** Minutos ate o inicio da janela noturna (0 se ja dentro). */
    static int minutosAteInicio(int agoraMin, int ini, int fim) {
        if (naJanela(agoraMin, ini, fim)) return 0;
        int d = ini - agoraMin;
        return d > 0 ? d : d + 24 * 60;
    }

    static boolean deveApagarCedo(boolean inteligente, boolean noturnoLigado,
            int agoraMin, int ini, int fim, double lux,
            boolean presencaConhecida, long ultimaPresencaMs, long agoraMs,
            boolean sonecaAtiva) {
        if (!inteligente || !noturnoLigado || sonecaAtiva) return false;
        if (naJanela(agoraMin, ini, fim)) return false; // janela normal cuida
        if (minutosAteInicio(agoraMin, ini, fim) > ANTECIPA_MAX_MIN)
            return false;
        if (lux < 0 || lux > LUX_ESCURO) return false; // quarto claro: nao
        if (!presencaConhecida || ultimaPresencaMs <= 0) return false;
        return agoraMs - ultimaPresencaMs >= AUSENCIA_CEDO_MS;
    }

    static boolean presencaPodeAcordar(boolean inteligente, int agoraMin,
                                       int mioloIni, int mioloFim) {
        if (!inteligente) return true;
        return !naJanela(agoraMin, mioloIni, mioloFim);
    }

    // ---------- cola Android (chamada pelo Noturno) ----------
    static boolean apagarCedoAgora(Context c) {
        Calendar cal = Calendar.getInstance();
        int agoraMin = cal.get(Calendar.HOUR_OF_DAY) * 60
                + cal.get(Calendar.MINUTE);
        boolean soneca = System.currentTimeMillis()
                <= prefs(c).getLong("noturno_soneca_ate", 0);
        return deveApagarCedo(ligado(c), Noturno.ligado(c), agoraMin,
                Noturno.inicioMin(c), Noturno.fimMin(c), Brilho.luxAtual,
                PresencaService.ligada(c), PresencaService.ultimaPresencaMs,
                System.currentTimeMillis(), soneca);
    }

    static boolean presencaPodeAcordarAgora(Context c) {
        Calendar cal = Calendar.getInstance();
        int agoraMin = cal.get(Calendar.HOUR_OF_DAY) * 60
                + cal.get(Calendar.MINUTE);
        return presencaPodeAcordar(ligado(c), agoraMin,
                mioloInicioMin(c), mioloFimMin(c));
    }
}
