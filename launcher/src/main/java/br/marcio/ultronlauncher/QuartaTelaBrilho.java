package br.marcio.ultronlauncher;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Process;
import android.util.Log;

/**
 * REGRA do Marcio (29/12/2026): com a Echo como 4a tela do Windows
 * (spacedesk Viewer em primeiro plano), brilho SEMPRE 100%, sem
 * excecao — sensor de luz e presenca nao escurecem nesse modo.
 * Ao sair do viewer, volta a regra normal (sensor/presenca).
 *
 * Deteccao: UsageStatsManager (eventos MOVE_TO_FOREGROUND), chamado
 * a cada 3s pelo InterfoneService (foreground sempre ligado).
 * Exige appop GET_USAGE_STATS concedido via ADB:
 *   appops set --uid br.marcio.ultronlauncher android:get_usage_stats allow
 */
class QuartaTelaBrilho {
    static final String TAG = "UltronQuartaBrilho";
    private static final String[] PACOTES_SPACEDESK = {
            "ph.spacedesk.beta", "com.datronicsoft.spacedesk",
            "ph.spacedesk.viewer", "com.spacedesk.viewer"};

    private static String ultimoPacoteFrente = null;
    private static long ultimaConsulta = 0;
    private static boolean avisouSemPermissao = false;

    static boolean ehSpacedesk(String pacote) {
        if (pacote == null) return false;
        for (String p : PACOTES_SPACEDESK) if (p.equals(pacote)) return true;
        return pacote.toLowerCase().contains("spacedesk");
    }

    /** Chamado a cada ciclo (3s). Forca 255 com viewer na frente. */
    static void verificar(Context c) {
        try {
            String frente = pacoteEmPrimeiroPlano(c);
            if (frente == null) return; // sem permissao/eventos: nao mexe
            boolean ativa = ehSpacedesk(frente);
            if (ativa != Brilho.quartaTelaAtiva) {
                Brilho.quartaTelaAtiva = ativa;
                if (ativa) {
                    Brilho.aplicarSistema(c, 1f);
                    Log.i(TAG, "viewer spacedesk em primeiro plano (" + frente
                            + ") -> brilho forcado 100% (255), sem excecao");
                } else {
                    float normal = Brilho.nivelAtual * Brilho.fatorPresenca;
                    Brilho.aplicarSistema(c, normal);
                    Log.i(TAG, "saiu do viewer (agora " + frente
                            + ") -> brilho volta ao sensor: "
                            + Math.round(normal * 100) + "%");
                }
            } else if (ativa) {
                // reafirma: nada pode escurecer a 4a tela
                Brilho.aplicarSistema(c, 1f);
            }
        } catch (Exception e) {
            Log.w(TAG, "verificacao quarta tela falhou", e);
        }
    }

    private static String pacoteEmPrimeiroPlano(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        int modo = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), c.getPackageName());
        if (modo != AppOpsManager.MODE_ALLOWED) {
            if (!avisouSemPermissao) {
                avisouSemPermissao = true;
                Log.w(TAG, "sem GET_USAGE_STATS: conceder via ADB appops set --uid "
                        + c.getPackageName() + " android:get_usage_stats allow");
            }
            return null;
        }
        UsageStatsManager usm = (UsageStatsManager)
                c.getSystemService(Context.USAGE_STATS_SERVICE);
        long agora = System.currentTimeMillis();
        // primeira consulta: semeia com 24h p/ saber quem ja estava na frente
        long inicio = ultimaConsulta == 0 ? agora - 24L * 3600 * 1000
                : ultimaConsulta - 5000;
        UsageEvents eventos = usm.queryEvents(inicio, agora);
        UsageEvents.Event e = new UsageEvents.Event();
        while (eventos.hasNextEvent()) {
            eventos.getNextEvent(e);
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                ultimoPacoteFrente = e.getPackageName();
            }
        }
        ultimaConsulta = agora;
        return ultimoPacoteFrente;
    }
}
