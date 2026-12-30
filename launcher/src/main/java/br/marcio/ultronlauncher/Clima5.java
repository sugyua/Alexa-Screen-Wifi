package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Item 42 - Clima 5 dias + alerta de chuva (Penha Circular, Open-Meteo,
 * gratis sem chave). Cache 30 min nas prefs; sem internet mostra o cache
 * com a idade, nunca previsao velha fingindo ser nova.
 * Alerta de chuva: probabilidade >=60% OU precip. >=1mm nas proximas 6h,
 * ou codigo WMO de chuva agora. Logica pura em alertaChuva()/resumoDias().
 */
final class Clima5 {
    private Clima5() {}
    static final String TAG = "UltronClima5";
    static final long CACHE_MS = 30L * 60 * 1000;
    static final String URL =
            "https://api.open-meteo.com/v1/forecast?latitude=-22.841"
            + "&longitude=-43.277&timezone=America%2FSao_Paulo"
            + "&current=temperature_2m,weather_code,is_day"
            + "&hourly=precipitation_probability,precipitation,weather_code"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,"
            + "precipitation_probability_max,precipitation_sum"
            + "&forecast_days=5";

    static final class Dia {
        String data = ""; int codigo = -1;
        double maxC = Double.NaN, minC = Double.NaN;
        int probChuvaPct = -1; double chuvaMm = Double.NaN;
    }

    static boolean codigoChuva(int codigo) {
        return (codigo >= 51 && codigo <= 67) || (codigo >= 80 && codigo <= 82)
                || codigo >= 95;
    }

    /**
     * Alerta puro: prob/mm das proximas horas (ja fatiadas por quem chama).
     * Devolve texto do alerta ou "" sem alerta. Limiares conservadores p/
     * nao gritar chuva todo dia no Rio.
     */
    static String alertaChuva(int[] probPct, double[] mm, int codigoAgora) {
        int maiorProb = -1; double somaMm = 0; int emHoras = -1;
        if (probPct != null) {
            for (int i = 0; i < probPct.length; i++) {
                if (probPct[i] > maiorProb) maiorProb = probPct[i];
                if (emHoras < 0 && probPct[i] >= 60) emHoras = i;
            }
        }
        if (mm != null) for (double v : mm) if (!Double.isNaN(v)) somaMm += v;
        if (codigoChuva(codigoAgora)) return "🌧️ Chovendo agora na Penha";
        if (maiorProb >= 60) {
            return "🌧️ Chuva provável " + (emHoras <= 0 ? "na próxima hora"
                    : "em ~" + emHoras + "h") + " (" + maiorProb + "%)";
        }
        if (somaMm >= 1.0) {
            return String.format(Locale.US,
                    "🌧️ Chuva nas próximas horas (~%.1f mm)", somaMm);
        }
        return "";
    }

    static String nomeDia(String iso, int indice) {
        if (indice == 0) return "Hoje";
        if (indice == 1) return "Amanhã";
        // yyyy-MM-dd -> dd/MM (sem Calendar: puro e testavel)
        if (iso != null && iso.length() >= 10)
            return iso.substring(8, 10) + "/" + iso.substring(5, 7);
        return "Dia " + (indice + 1);
    }

    static String resumoDias(List<Dia> dias) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dias.size(); i++) {
            Dia d = dias.get(i);
            if (i > 0) sb.append('\n');
            sb.append(nomeDia(d.data, i)).append(": ")
              .append(MainActivity.condicaoTempo(d.codigo, true))
              .append(String.format(Locale.US, "  %.0f°–%.0f°", d.minC, d.maxC));
            if (d.probChuvaPct >= 0)
                sb.append("  chuva ").append(d.probChuvaPct).append('%');
            if (!Double.isNaN(d.chuvaMm) && d.chuvaMm >= 0.1)
                sb.append(String.format(Locale.US, " (%.1f mm)", d.chuvaMm));
        }
        return sb.toString();
    }

    // ---------- cola Android ----------
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }
    static volatile String alertaAtual = "";
    static volatile String resumoAtual = "";
    private static volatile long buscandoDesde = 0;

    /** Texto pronto p/ linha da inicial/Casa ("" sem alerta/cache velho). */
    static String alertaCache(Context c) {
        long quando = prefs(c).getLong("clima5_quando", 0);
        if (System.currentTimeMillis() - quando > 3L * 3600 * 1000) return "";
        return prefs(c).getString("clima5_alerta", "");
    }
    static String resumoCache(Context c) {
        String r = prefs(c).getString("clima5_resumo", "");
        long quando = prefs(c).getLong("clima5_quando", 0);
        if (r.isEmpty()) return "Previsão ainda não baixada (precisa internet).";
        long idadeMin = Math.max(0,
                (System.currentTimeMillis() - quando) / 60000L);
        return r + "\n(atualizado há " + idadeMin + " min · Open-Meteo)";
    }

    /** Busca se cache venceu; chamar de thread qualquer, nao bloqueia UI. */
    static void atualizarSeVelho(Context c) {
        long agora = System.currentTimeMillis();
        if (agora - prefs(c).getLong("clima5_quando", 0) < CACHE_MS) {
            alertaAtual = alertaCache(c);
            return;
        }
        if (agora - buscandoDesde < 60000L) return;
        buscandoDesde = agora;
        final Context app = c.getApplicationContext();
        new Thread(() -> buscar(app)).start();
    }

    private static void buscar(Context c) {
        try {
            JSONObject raiz = new JSONObject(MainActivity.baixar(URL));
            JSONObject diario = raiz.getJSONObject("daily");
            JSONArray datas = diario.getJSONArray("time");
            List<Dia> dias = new ArrayList<>();
            for (int i = 0; i < Math.min(5, datas.length()); i++) {
                Dia d = new Dia();
                d.data = datas.optString(i);
                d.codigo = diario.getJSONArray("weather_code").optInt(i, -1);
                d.maxC = diario.getJSONArray("temperature_2m_max").optDouble(i);
                d.minC = diario.getJSONArray("temperature_2m_min").optDouble(i);
                d.probChuvaPct = diario
                        .getJSONArray("precipitation_probability_max").optInt(i, -1);
                d.chuvaMm = diario.getJSONArray("precipitation_sum").optDouble(i);
                dias.add(d);
            }
            // proximas 6h a partir da hora atual do payload
            JSONObject hora = raiz.getJSONObject("hourly");
            JSONArray tempos = hora.getJSONArray("time");
            String agoraIso = raiz.getJSONObject("current").optString("time", "");
            int inicio = 0;
            for (int i = 0; i < tempos.length(); i++) {
                if (tempos.optString(i).compareTo(agoraIso) >= 0) {
                    inicio = Math.max(0, i - 1); break;
                }
            }
            int n = Math.min(6, tempos.length() - inicio);
            int[] prob = new int[Math.max(0, n)];
            double[] mm = new double[Math.max(0, n)];
            for (int i = 0; i < n; i++) {
                prob[i] = hora.getJSONArray("precipitation_probability")
                        .optInt(inicio + i, -1);
                mm[i] = hora.getJSONArray("precipitation")
                        .optDouble(inicio + i, 0);
            }
            int codigoAgora = raiz.getJSONObject("current")
                    .optInt("weather_code", -1);
            String alerta = alertaChuva(prob, mm, codigoAgora);
            String resumo = resumoDias(dias);
            alertaAtual = alerta;
            resumoAtual = resumo;
            prefs(c).edit()
                    .putString("clima5_alerta", alerta)
                    .putString("clima5_resumo", resumo)
                    .putLong("clima5_quando", System.currentTimeMillis())
                    .apply();
            Log.i(TAG, "5 dias ok; alerta='" + alerta + "'");
        } catch (Exception e) {
            Log.w(TAG, "clima5 falhou (cache segue valendo)", e);
        }
    }
}
