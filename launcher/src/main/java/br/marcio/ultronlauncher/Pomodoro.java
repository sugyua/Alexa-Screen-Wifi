package br.marcio.ultronlauncher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Pomodoro Ultron: estado persistido na Echo (sobrevive sair da tela e
 * reboot), alarme exato na troca de fase, bipe local sempre e voz pelo
 * PC quando ele esta ligado (a ROM nao tem motor TTS).
 */
public class Pomodoro {
    static final String TAG = "UltronPomodoro";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static boolean ativo(Context c) { return prefs(c).getBoolean("pomo_ativo", false); }
    static boolean pausado(Context c) { return prefs(c).getBoolean("pomo_pausado", false); }
    static String fase(Context c) { return prefs(c).getString("pomo_fase", "foco"); }
    static int focoSeg(Context c) { return prefs(c).getInt("pomo_foco_seg", 25 * 60); }
    static int pausaSeg(Context c) { return prefs(c).getInt("pomo_pausa_seg", 5 * 60); }
    static int cicloAtual(Context c) { return prefs(c).getInt("pomo_ciclo", 1); }

    static int ciclosHoje(Context c) {
        String hoje = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
        if (!hoje.equals(prefs(c).getString("pomo_dia", ""))) return 0;
        return prefs(c).getInt("pomo_ciclos_dia", 0);
    }

    static long duracaoFaseMs(Context c) {
        String f = fase(c);
        if ("foco".equals(f)) return focoSeg(c) * 1000L;
        if ("pausa_longa".equals(f)) return pausaSeg(c) * 3L * 1000L;
        return pausaSeg(c) * 1000L;
    }

    static long restanteMs(Context c) {
        if (!ativo(c)) return duracaoFaseMs(c);
        if (pausado(c)) return prefs(c).getLong("pomo_restante_ms", duracaoFaseMs(c));
        return Math.max(0, prefs(c).getLong("pomo_fim_ms", 0) - System.currentTimeMillis());
    }

    static void iniciar(Context c, int focoSeg, int pausaSeg) {
        prefs(c).edit()
                .putBoolean("pomo_ativo", true)
                .putBoolean("pomo_pausado", false)
                .putString("pomo_fase", "foco")
                .putInt("pomo_foco_seg", focoSeg)
                .putInt("pomo_pausa_seg", pausaSeg)
                .putInt("pomo_ciclo", 1)
                .putLong("pomo_fim_ms", System.currentTimeMillis() + focoSeg * 1000L)
                .apply();
        agendar(c);
        Log.i(TAG, "iniciado foco=" + focoSeg + "s pausa=" + pausaSeg + "s");
    }

    static void pausar(Context c) {
        if (!ativo(c) || pausado(c)) return;
        prefs(c).edit().putBoolean("pomo_pausado", true)
                .putLong("pomo_restante_ms", restanteMs(c)).apply();
        cancelarAlarme(c);
        Log.i(TAG, "pausado restante=" + restanteMs(c) / 1000 + "s");
    }

    static void continuar(Context c) {
        if (!ativo(c) || !pausado(c)) return;
        prefs(c).edit().putBoolean("pomo_pausado", false)
                .putLong("pomo_fim_ms", System.currentTimeMillis() + restanteMs(c))
                .apply();
        agendar(c);
        Log.i(TAG, "continuou fase=" + fase(c));
    }

    static void encerrar(Context c) {
        prefs(c).edit().putBoolean("pomo_ativo", false)
                .putBoolean("pomo_pausado", false).apply();
        cancelarAlarme(c);
        Log.i(TAG, "encerrado ciclos_hoje=" + ciclosHoje(c));
    }

    /** Avanca de fase (fim natural ou pular). Retorna a nova fase. */
    static String avancar(Context c, boolean natural) {
        String atual = fase(c);
        String nova;
        SharedPreferences.Editor e = prefs(c).edit();
        if ("foco".equals(atual)) {
            if (natural) {
                String hoje = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date());
                int ciclos = ciclosHoje(c) + 1;
                e.putString("pomo_dia", hoje).putInt("pomo_ciclos_dia", ciclos);
                Log.i(TAG, "ciclo de foco concluido; ciclos_hoje=" + ciclos);
            }
            nova = (cicloAtual(c) % 4 == 0) ? "pausa_longa" : "pausa";
        } else {
            nova = "foco";
            e.putInt("pomo_ciclo", cicloAtual(c) + 1);
        }
        e.putString("pomo_fase", nova).putBoolean("pomo_pausado", false).apply();
        prefs(c).edit().putLong("pomo_fim_ms",
                System.currentTimeMillis() + duracaoFaseMs(c)).apply();
        agendar(c);
        Log.i(TAG, "fase " + atual + " -> " + nova + (natural ? " (fim)" : " (pulou)"));
        return nova;
    }

    private static PendingIntent pendente(Context c) {
        Intent i = new Intent(c, PomodoroReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, 70707, i, flags);
    }

    static void agendar(Context c) {
        if (!ativo(c) || pausado(c)) return;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long quando = Math.max(prefs(c).getLong("pomo_fim_ms", 0),
                System.currentTimeMillis() + 1000);
        if (Build.VERSION.SDK_INT >= 23) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pendente(c));
        } else {
            am.setExact(AlarmManager.RTC_WAKEUP, quando, pendente(c));
        }
    }

    private static void cancelarAlarme(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pendente(c));
    }

    /** Bipe local (sempre) + voz pelo PC se ele responder. */
    static void anunciar(Context c, String novaFase) {
        try {
            ToneGenerator tom = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
            tom.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900);
        } catch (Exception e) {
            Log.w(TAG, "bipe falhou", e);
        }
        String frase;
        switch (novaFase) {
            case "pausa": frase = "Pomodoro. Foco concluído, Marcio. Hora da pausa."; break;
            case "pausa_longa": frase = "Pomodoro. Quatro ciclos feitos. Pausa longa, Marcio."; break;
            default: frase = "Pomodoro. Pausa acabou. De volta ao foco, Marcio.";
        }
        falarPeloPc(c, frase);
    }

    private static void falarPeloPc(Context c, String frase) {
        String pc = prefs(c).getString("pc_url", "");
        if (pc.isEmpty()) {
            Log.i(TAG, "sem PC configurado: so bipe");
            return;
        }
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(pc + "/api/falar").openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(20000);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                String corpo = "{\"texto\":\"" + frase.replace("\"", "'") + "\"}";
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(corpo.getBytes("UTF-8"));
                }
                if (conn.getResponseCode() != 200) {
                    Log.i(TAG, "voz pelo PC indisponivel (HTTP "
                            + conn.getResponseCode() + "); so bipe");
                    return;
                }
                File tmp = new File(c.getCacheDir(), "pomodoro-voz.wav");
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioStreamType(AudioManager.STREAM_ALARM);
                mp.setDataSource(tmp.getAbsolutePath());
                mp.setOnCompletionListener(MediaPlayer::release);
                mp.prepare();
                mp.start();
                Log.i(TAG, "voz pelo PC tocando: " + frase);
            } catch (Exception e) {
                Log.i(TAG, "PC desligado/sem voz; so bipe (" + e.getMessage() + ")");
            }
        }).start();
    }

    static String rotuloFase(String fase) {
        switch (fase) {
            case "pausa": return "PAUSA";
            case "pausa_longa": return "PAUSA LONGA";
            default: return "FOCO";
        }
    }

    static String mmss(long ms) {
        long s = (ms + 999) / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }
}
