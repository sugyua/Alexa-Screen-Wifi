package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.List;

/**
 * Item 30 das 50 ideias: perfis da quarta tela (spacedesk) Jogar/Texto/
 * Filme + reconectar em 1 toque.
 *
 * HONESTIDADE (verificado no manual oficial, 30/12/2026): o spacedesk
 * Viewer e um app fechado de terceiro. Ele NAO expoe API, intent com
 * extras documentados nem arquivo de configuracao que outro app possa
 * escrever (sandbox do Android: as preferencias dele sao privadas).
 * Logo, NENHUM launcher consegue trocar FPS/qualidade/resolucao dele
 * por codigo. O que da pra fazer de verdade, e e o que este modulo faz:
 *  1. guardar o perfil escolhido pelo Marcio;
 *  2. mostrar o passo a passo EXATO (menu do viewer) daquele perfil,
 *     pra aplicar uma vez — o viewer lembra as configuracoes;
 *  3. "reconectar 1 toque": abrir o viewer; com Automatic Connect +
 *     Auto-reconnect ligados DENTRO do viewer (Settings), ele reconecta
 *     sozinho no PC ao abrir e apos queda/sleep.
 * Doc completa: echo-android/perfis-spacedesk.md
 */
final class SpacedeskPerfis {
    private SpacedeskPerfis() {}

    static final String[] NOMES = {"JOGAR", "TEXTO", "FILME"};

    /** Valores recomendados p/ a tela 1280x800 da Echo (Wi-Fi de casa). */
    static final String[][] VALORES = {
        // Jogar: fluidez manda; imagem pode comprimir mais.
        {"Resolucao: nativa (1280x800) ou 1024x640 se engasgar",
         "Custom FPS rate: 60 (teto do painel)",
         "Qualidade/compressao: media-baixa (performance)",
         "Encoding: hardware se houver; senao software",
         "Audio Speaker: desligado (som sai no PC/fone)"},
        // Texto: nitidez manda; tela quase parada gasta pouca rede.
        {"Resolucao: nativa (1280x800), escala do Windows 125-150%",
         "Custom FPS rate: 15-30 (chega p/ ler/rolar devagar)",
         "Qualidade/compressao: alta (qualidade maxima)",
         "Cor: 24-bit se a opcao existir",
         "Audio Speaker: desligado"},
        // Filme: equilibrio; 30 fps casa com video comum.
        {"Resolucao: nativa (1280x800)",
         "Custom FPS rate: 30",
         "Qualidade/compressao: alta-media",
         "Encoding: hardware se houver",
         "Audio Speaker: LIGADO (som do filme na Echo)"},
    };

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static int atual(Context c) {
        int i = prefs(c).getInt("spacedesk_perfil", 1);
        return (i >= 0 && i < NOMES.length) ? i : 1;
    }

    static void escolher(Context c, int i) {
        if (i < 0 || i >= NOMES.length) return;
        prefs(c).edit().putInt("spacedesk_perfil", i).apply();
    }

    /** Texto pronto p/ tela: perfil + onde mexer no viewer. */
    static String instrucoes(Context c) {
        int i = atual(c);
        StringBuilder sb = new StringBuilder();
        sb.append("Perfil ").append(NOMES[i])
          .append(" — aplica 1x dentro do spacedesk Viewer")
          .append(" (Menu > Settings); ele lembra depois:\n");
        for (String v : VALORES[i]) sb.append("• ").append(v).append("\n");
        sb.append("• Settings > Connection/Automatic Connect: ligar")
          .append(" Automatic Connect (IP do PC) + Auto-reconnect")
          .append(" — e isso que faz o RECONECTAR ser 1 toque.\n");
        sb.append("O Ultron nao consegue mudar essas opcoes por voce:")
          .append(" o viewer e fechado e nao tem API publica.");
        return sb.toString();
    }

    /** Intent do viewer instalado, ou null. Mesma busca do MainActivity. */
    static Intent intentViewer(Context c) {
        String[] pacotes = {"ph.spacedesk.beta", "com.datronicsoft.spacedesk",
                "ph.spacedesk.viewer", "com.spacedesk.viewer"};
        PackageManager pm = c.getPackageManager();
        for (String p : pacotes) {
            Intent i = pm.getLaunchIntentForPackage(p);
            if (i != null) return i;
        }
        try {
            Intent busca = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(busca, 0);
            for (ResolveInfo r : apps) {
                CharSequence rotulo = r.loadLabel(pm);
                if (rotulo != null
                        && rotulo.toString().toLowerCase().contains("spacedesk")) {
                    return pm.getLaunchIntentForPackage(r.activityInfo.packageName);
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Reconectar 1 toque: abre o viewer (o Auto-reconnect dele faz o
     * resto). Retorna false se o viewer nao estiver instalado.
     */
    static boolean reconectar(Context c) {
        Intent i = intentViewer(c);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
        return true;
    }
}
