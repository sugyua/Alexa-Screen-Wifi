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

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** Central de avisos local: persiste na Echo, sobrevive a reboot. */
public class Avisos {
    static final String TAG = "UltronAvisos";

    static class Aviso {
        long id; String texto; long quando; String tipo; int dias; // dias: bitmask seg=1..dom=64, 0=uma vez
        Aviso(long id, String texto, long quando, String tipo, int dias) {
            this.id = id; this.texto = texto; this.quando = quando; this.tipo = tipo; this.dias = dias;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static synchronized List<Aviso> listar(Context c) {
        List<Aviso> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("avisos", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new Aviso(o.getLong("id"), o.getString("texto"),
                        o.getLong("quando"), o.optString("tipo", "lembrete"), o.optInt("dias", 0)));
            }
        } catch (Exception e) { Log.w(TAG, "ler avisos", e); }
        Collections.sort(out, (a, b) -> Long.compare(a.quando, b.quando));
        return out;
    }

    private static synchronized void salvar(Context c, List<Aviso> lista) {
        JSONArray arr = new JSONArray();
        try {
            for (Aviso a : lista) arr.put(new JSONObject()
                    .put("id", a.id).put("texto", a.texto).put("quando", a.quando)
                    .put("tipo", a.tipo).put("dias", a.dias));
        } catch (Exception e) { Log.w(TAG, "salvar avisos", e); }
        prefs(c).edit().putString("avisos", arr.toString()).apply();
    }

    static Aviso criar(Context c, String texto, long quando, String tipo, int dias) {
        List<Aviso> lista = listar(c);
        Aviso a = new Aviso(System.currentTimeMillis(), texto, quando, tipo, dias);
        lista.add(a);
        salvar(c, lista);
        agendar(c, a);
        Log.i(TAG, "criado " + tipo + " '" + texto + "' para " + quando);
        return a;
    }

    static void apagar(Context c, long id) {
        List<Aviso> lista = listar(c);
        lista.removeIf(a -> a.id == id);
        salvar(c, lista);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pendente(c, id));
    }

    /** Depois do disparo: recorrente reagenda; uma vez, remove. */
    static void concluir(Context c, long id) {
        List<Aviso> lista = listar(c);
        for (Aviso a : lista) {
            if (a.id == id && a.dias != 0) {
                a.quando = proximaOcorrencia(a.quando, a.dias);
                salvar(c, lista);
                agendar(c, a);
                return;
            }
        }
        apagar(c, id);
    }

    static long proximaOcorrencia(long base, int dias) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(base);
        int hora = cal.get(Calendar.HOUR_OF_DAY), min = cal.get(Calendar.MINUTE);
        for (int i = 1; i <= 8; i++) {
            Calendar cand = Calendar.getInstance();
            cand.add(Calendar.DAY_OF_YEAR, i);
            cand.set(Calendar.HOUR_OF_DAY, hora);
            cand.set(Calendar.MINUTE, min);
            cand.set(Calendar.SECOND, 0);
            int dow = cand.get(Calendar.DAY_OF_WEEK); // dom=1..sab=7
            int bit = 1 << ((dow + 5) % 7); // seg=1, ter=2, ..., dom=64
            if ((dias & bit) != 0) return cand.getTimeInMillis();
        }
        return System.currentTimeMillis() + 24L * 3600 * 1000;
    }

    private static PendingIntent pendente(Context c, long id) {
        Intent i = new Intent(c, AvisoReceiver.class).putExtra("id", id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, (int) (id & 0x7fffffff), i, flags);
    }

    static void agendar(Context c, Aviso a) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long quando = Math.max(a.quando, System.currentTimeMillis() + 1000);
        if (Build.VERSION.SDK_INT >= 23) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pendente(c, a.id));
        } else {
            am.setExact(AlarmManager.RTC_WAKEUP, quando, pendente(c, a.id));
        }
    }

    static void reagendarTodos(Context c) {
        for (Aviso a : listar(c)) {
            if (a.quando <= System.currentTimeMillis() && a.dias != 0) {
                a.quando = proximaOcorrencia(a.quando, a.dias);
            }
            agendar(c, a);
        }
        // persiste eventuais recorrentes empurrados
        salvar(c, listar(c));
    }

    static Aviso buscar(Context c, long id) {
        for (Aviso a : listar(c)) if (a.id == id) return a;
        return null;
    }

    static String rotuloDias(int dias) {
        if (dias == 0) return "";
        if (dias == 127) return " · todo dia";
        if (dias == 31) return " · seg a sex";
        String[] nomes = {"seg", "ter", "qua", "qui", "sex", "sáb", "dom"};
        StringBuilder sb = new StringBuilder(" · ");
        for (int i = 0; i < 7; i++) if ((dias & (1 << i)) != 0) sb.append(nomes[i]).append(' ');
        return sb.toString().trim();
    }
}
