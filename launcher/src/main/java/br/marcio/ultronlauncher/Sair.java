package br.marcio.ultronlauncher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Hora de sair: destino + horario de chegada configurados NA Echo.
 * Trajeto pela rota publica do OSRM (sem chave) + margem dele.
 * HONESTO: nao existe transito ao vivo gratis sem chave; o tempo e o
 * da rota livre, rotulado na tela. Onibus = estimativa pela rota de
 * carro (sem horario de onibus ao vivo), tambem rotulado.
 * Funciona sem PC: so a internet da Echo p/ atualizar a rota; sem
 * internet usa o ultimo trajeto salvo e os alarmes seguem.
 */
public class Sair {
    static final String TAG = "UltronSair";
    // Penha Circular, Rio de Janeiro (origem padrao, bairro dele)
    static final double ORIGEM_LAT = -22.841, ORIGEM_LON = -43.277;
    static final String[] DIAS_CURTO = {"Seg", "Ter", "Qua", "Qui", "Sex", "Sab", "Dom"};

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static boolean ativo(Context c) { return prefs(c).getBoolean("sair_ativo", false); }
    static String destino(Context c) { return prefs(c).getString("sair_destino", ""); }
    static String destinoAchado(Context c) { return prefs(c).getString("sair_destino_achado", ""); }
    static int chegadaMin(Context c) { return prefs(c).getInt("sair_chegada_min", 8 * 60); }
    static int margemMin(Context c) { return prefs(c).getInt("sair_margem_min", 15); }
    static String meio(Context c) { return prefs(c).getString("sair_meio", "carro"); }
    /** bit 0=seg ... bit 6=dom; padrao seg-sex. */
    static int dias(Context c) { return prefs(c).getInt("sair_dias", 0b0011111); }
    static int trajetoMin(Context c) { return prefs(c).getInt("sair_trajeto_min", -1); }
    static long trajetoAtualizadoMs(Context c) { return prefs(c).getLong("sair_trajeto_ms", 0); }

    static String rotuloMeio(String meio) {
        switch (meio) {
            case "onibus": return "ônibus (estimado pela rota de carro)";
            case "pe": return "a pé";
            default: return "carro";
        }
    }

    /** Proxima saida (ms) ou -1 se inativo/sem trajeto/sem dia. */
    static long proximaSaidaMs(Context c) {
        if (!ativo(c) || trajetoMin(c) < 0) return -1;
        long agora = System.currentTimeMillis();
        for (int d = 0; d < 8; d++) {
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_YEAR, d);
            int bit = bitDoDia(cal);
            if ((dias(c) & (1 << bit)) == 0) continue;
            cal.set(Calendar.HOUR_OF_DAY, chegadaMin(c) / 60);
            cal.set(Calendar.MINUTE, chegadaMin(c) % 60);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long sair = cal.getTimeInMillis()
                    - (trajetoMin(c) + margemMin(c)) * 60_000L;
            if (sair > agora) return sair;
        }
        return -1;
    }

    private static int bitDoDia(Calendar cal) {
        int dow = cal.get(Calendar.DAY_OF_WEEK); // 1=dom .. 7=sab
        return (dow + 5) % 7; // seg=0 .. dom=6
    }

    static String linhaInicial(Context c) {
        long sair = proximaSaidaMs(c);
        if (sair < 0) return "";
        String quando = new SimpleDateFormat("EEE HH:mm", new Locale("pt", "BR"))
                .format(new Date(sair));
        return "\uD83D\uDEAA Sair " + quando + " — trajeto ~" + trajetoMin(c)
                + " min + margem " + margemMin(c) + " (sem trânsito ao vivo)";
    }

    private static PendingIntent pendente(Context c, int codigo, String tipo) {
        Intent i = new Intent(c, SairReceiver.class);
        i.putExtra("tipo", tipo);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, codigo, i, flags);
    }

    /** Agenda aviso 10 min antes + hora de sair; reagenda sozinho depois. */
    static void agendar(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.cancel(pendente(c, 80801, "antes"));
        am.cancel(pendente(c, 80802, "sair"));
        long sair = proximaSaidaMs(c);
        if (sair < 0) {
            Log.i(TAG, "sem agendamento (ativo=" + ativo(c)
                    + " trajeto=" + trajetoMin(c) + ")");
            return;
        }
        long agora = System.currentTimeMillis();
        if (sair - 10 * 60_000L > agora) {
            exato(am, sair - 10 * 60_000L, pendente(c, 80801, "antes"));
        }
        exato(am, sair, pendente(c, 80802, "sair"));
        Log.i(TAG, "agendado sair=" + new Date(sair) + " trajeto="
                + trajetoMin(c) + "min margem=" + margemMin(c) + "min meio=" + meio(c));
    }

    private static void exato(AlarmManager am, long quando, PendingIntent pi) {
        if (Build.VERSION.SDK_INT >= 23) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pi);
        } else {
            am.setExact(AlarmManager.RTC_WAKEUP, quando, pi);
        }
    }

    /** Aviso forcado de teste (segundos), sem mexer na configuracao. */
    static void forcarAvisoTeste(Context c, int segundos) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        exato(am, System.currentTimeMillis() + segundos * 1000L,
                pendente(c, 80803, "teste"));
        Log.i(TAG, "aviso de teste em " + segundos + "s");
    }

    interface Pronto { void ok(String resumo); void erro(String msg); }

    /**
     * Geocodifica o destino (Nominatim/OSM, gratis, limitado a regiao
     * metropolitana do Rio) e busca a rota (OSRM publico). Salva o
     * trajeto e reagenda. Roda em thread propria.
     */
    static void atualizarRota(Context c, Pronto pronto) {
        new Thread(() -> {
            try {
                String destino = destino(c).trim();
                if (destino.isEmpty()) throw new Exception("destino vazio");
                String q = URLEncoder.encode(destino, "UTF-8");
                String geoUrl = "https://nominatim.openstreetmap.org/search"
                        + "?format=json&limit=1&countrycodes=br"
                        + "&viewbox=-43.8,-22.6,-42.8,-23.1&bounded=1&q=" + q;
                JSONArray arr = new JSONArray(baixar(geoUrl));
                if (arr.length() == 0) throw new Exception(
                        "destino nao achado no mapa: " + destino);
                JSONObject lugar = arr.getJSONObject(0);
                double lat = lugar.getDouble("lat"), lon = lugar.getDouble("lon");
                String achado = lugar.optString("display_name", destino);

                String perfil = "pe".equals(meio(c)) ? "foot" : "driving";
                String rotaUrl = "https://router.project-osrm.org/route/v1/" + perfil
                        + "/" + ORIGEM_LON + "," + ORIGEM_LAT
                        + ";" + lon + "," + lat + "?overview=false";
                JSONObject rota = new JSONObject(baixar(rotaUrl));
                if (!"Ok".equals(rota.optString("code"))) {
                    throw new Exception("rota nao encontrada (" + rota.optString("code") + ")");
                }
                JSONObject r0 = rota.getJSONArray("routes").getJSONObject(0);
                int minutos = (int) Math.round(r0.getDouble("duration") / 60.0);
                double km = r0.getDouble("distance") / 1000.0;

                prefs(c).edit()
                        .putString("sair_destino_achado", achado)
                        .putInt("sair_trajeto_min", minutos)
                        .putLong("sair_trajeto_ms", System.currentTimeMillis())
                        .apply();
                agendar(c);
                String resumo = "trajeto ~" + minutos + " min (" + String.format(
                        new Locale("pt", "BR"), "%.1f km", km) + ", " + rotuloMeio(meio(c))
                        + ", sem trânsito ao vivo) para " + achado;
                Log.i(TAG, "rota atualizada: " + resumo);
                pronto.ok(resumo);
            } catch (Exception e) {
                Log.w(TAG, "rota falhou", e);
                pronto.erro(String.valueOf(e.getMessage()));
            }
        }).start();
    }

    /** Atualiza a rota se estiver velha (>6h) e ativo; chamado da inicial. */
    static void atualizarSeVelha(Context c) {
        if (!ativo(c) || destino(c).isEmpty()) return;
        if (System.currentTimeMillis() - trajetoAtualizadoMs(c) < 6 * 3600_000L) return;
        atualizarRota(c, new Pronto() {
            public void ok(String r) { }
            public void erro(String m) { }
        });
    }

    private static String baixar(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setRequestProperty("User-Agent", "UltronEcho/1.0 (uso pessoal, Marcio)");
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
            String linha;
            while ((linha = br.readLine()) != null) sb.append(linha);
        }
        return sb.toString();
    }
}
