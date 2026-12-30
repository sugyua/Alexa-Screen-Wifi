package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Item 43 - Canal: delta do dia, idade do dado e alerta de outlier.
 * Guarda 1 snapshot por dia (views YouTube / seguidores TT+IG) nas prefs;
 * delta = hoje - ultimo dia anterior (nunca acumulado sozinho, regra do
 * Marcio: dia por dia). Outlier: delta >= 500 E >= 5x a mediana dos
 * deltas anteriores (com pelo menos 3 dias de base) - senao e so um dia
 * bom, nao "explodiu". Logica pura em delta()/ehOutlier()/idadeTexto().
 */
final class CanalDelta {
    private CanalDelta() {}
    static final long OUTLIER_MIN = 500;
    static final double OUTLIER_FATOR = 5.0;

    /** Snapshot diario codificado "diaEpoch:ytViews:ttSeg:igSeg;..." */
    static final class Dia {
        long diaEpoch; long ytViews = -1, ttSeg = -1, igSeg = -1;
    }

    static List<Dia> decodificar(String s) {
        List<Dia> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String parte : s.split(";")) {
            try {
                String[] f = parte.split(":", -1);
                Dia d = new Dia();
                d.diaEpoch = Long.parseLong(f[0]);
                d.ytViews = Long.parseLong(f[1]);
                d.ttSeg = Long.parseLong(f[2]);
                d.igSeg = Long.parseLong(f[3]);
                out.add(d);
            } catch (Exception ignored) { }
        }
        Collections.sort(out, (a, b) -> Long.compare(a.diaEpoch, b.diaEpoch));
        return out;
    }

    static String codificar(List<Dia> dias) {
        StringBuilder sb = new StringBuilder();
        for (Dia d : dias) {
            if (sb.length() > 0) sb.append(';');
            sb.append(d.diaEpoch).append(':').append(d.ytViews)
              .append(':').append(d.ttSeg).append(':').append(d.igSeg);
        }
        return sb.toString();
    }

    /** Insere/atualiza o dia (mesmo dia = fica o maior valor, nao regride). */
    static List<Dia> registrar(List<Dia> dias, Dia novo, int maxDias) {
        List<Dia> out = new ArrayList<>(dias);
        boolean achou = false;
        for (Dia d : out) {
            if (d.diaEpoch == novo.diaEpoch) {
                d.ytViews = Math.max(d.ytViews, novo.ytViews);
                d.ttSeg = Math.max(d.ttSeg, novo.ttSeg);
                d.igSeg = Math.max(d.igSeg, novo.igSeg);
                achou = true;
            }
        }
        if (!achou) out.add(novo);
        Collections.sort(out, (a, b) -> Long.compare(a.diaEpoch, b.diaEpoch));
        while (out.size() > maxDias) out.remove(0);
        return out;
    }

    private static long valor(Dia d, String campo) {
        if ("yt".equals(campo)) return d.ytViews;
        if ("tt".equals(campo)) return d.ttSeg;
        return d.igSeg;
    }

    /** Deltas dia-a-dia conhecidos (ignora buraco de coleta). */
    static List<Long> deltas(List<Dia> dias, String campo) {
        List<Long> out = new ArrayList<>();
        long anterior = -1;
        for (Dia d : dias) {
            long v = valor(d, campo);
            if (v < 0) continue;
            if (anterior >= 0) out.add(v - anterior);
            anterior = v;
        }
        return out;
    }

    static long deltaUltimo(List<Dia> dias, String campo) {
        List<Long> ds = deltas(dias, campo);
        return ds.isEmpty() ? Long.MIN_VALUE : ds.get(ds.size() - 1);
    }

    static double mediana(List<Long> valores) {
        if (valores.isEmpty()) return Double.NaN;
        List<Long> copia = new ArrayList<>(valores);
        Collections.sort(copia);
        int meio = copia.size() / 2;
        return copia.size() % 2 == 1 ? copia.get(meio)
                : (copia.get(meio - 1) + copia.get(meio)) / 2.0;
    }

    static boolean ehOutlier(List<Dia> dias, String campo) {
        List<Long> ds = deltas(dias, campo);
        if (ds.size() < 4) return false; // precisa base: 3 anteriores + hoje
        long hoje = ds.get(ds.size() - 1);
        double base = mediana(ds.subList(0, ds.size() - 1));
        return hoje >= OUTLIER_MIN && base > 0 && hoje >= OUTLIER_FATOR * base;
    }

    static String idadeTexto(long coletadoEpochS, long agoraMs) {
        if (coletadoEpochS <= 0) return "idade desconhecida";
        long idadeS = Math.max(0, agoraMs / 1000 - coletadoEpochS);
        if (idadeS < 90) return "agora há pouco";
        if (idadeS < 3600) return "há " + (idadeS / 60) + " min";
        if (idadeS < 86400) return "há " + (idadeS / 3600) + " h";
        return "há " + (idadeS / 86400) + " dia(s)";
    }
    static boolean dadoVelho(long coletadoEpochS, long agoraMs) {
        return coletadoEpochS <= 0
                || agoraMs / 1000 - coletadoEpochS > 3600;
    }

    private static String fmt(long v) {
        return NumberFormat.getInstance(new Locale("pt", "BR")).format(v);
    }
    private static String sinal(long v) {
        return (v > 0 ? "+" : "") + fmt(v);
    }

    /** Linha pronta p/ CanalActivity; registra o snapshot do dia. */
    static String registrarEResumir(Context c, JSONObject dados) {
        SharedPreferences p = c.getSharedPreferences("ultron",
                Context.MODE_PRIVATE);
        Dia hoje = new Dia();
        hoje.diaEpoch = System.currentTimeMillis() / 86400000L;
        JSONObject yt = dados.optJSONObject("youtube");
        if (yt != null && !yt.isNull("views_total"))
            hoje.ytViews = yt.optLong("views_total");
        JSONObject tt = dados.optJSONObject("tiktok");
        if (tt != null && !tt.isNull("seguidores"))
            hoje.ttSeg = tt.optLong("seguidores");
        JSONObject ig = dados.optJSONObject("instagram");
        if (ig != null && !ig.isNull("seguidores"))
            hoje.igSeg = ig.optLong("seguidores");
        List<Dia> dias = registrar(decodificar(
                p.getString("canal_dias_csv", "")), hoje, 60);
        p.edit().putString("canal_dias_csv", codificar(dias)).apply();

        StringBuilder sb = new StringBuilder();
        long dYt = deltaUltimo(dias, "yt");
        if (dYt != Long.MIN_VALUE)
            sb.append("YouTube ").append(sinal(dYt)).append(" views desde ontem");
        long dTt = deltaUltimo(dias, "tt");
        if (dTt != Long.MIN_VALUE) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("TikTok ").append(sinal(dTt)).append(" seguidores");
        }
        long dIg = deltaUltimo(dias, "ig");
        if (dIg != Long.MIN_VALUE) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("Instagram ").append(sinal(dIg)).append(" seguidores");
        }
        if (sb.length() == 0)
            sb.append("Delta do dia: base de hoje gravada, comparo amanhã.");
        if (ehOutlier(dias, "yt"))
            sb.append("\n🔥 OUTLIER no YouTube: salto bem acima do padrão — "
                    + "vale olhar qual vídeo puxou.");
        if (ehOutlier(dias, "tt"))
            sb.append("\n🔥 OUTLIER no TikTok: salto bem acima do padrão.");
        long coletado = dados.optLong("coletado_em", 0);
        sb.append("\nDado de ").append(idadeTexto(coletado,
                System.currentTimeMillis()))
          .append(dadoVelho(coletado, System.currentTimeMillis())
                ? " ⚠️ velho (PC fora?)" : "");
        return sb.toString();
    }
}
