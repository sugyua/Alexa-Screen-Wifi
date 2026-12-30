package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Item 8 - Watchdog: autoteste pos-update + deteccao de crash loop +
 * log rotativo em arquivo (sobrevive a reboot/queda de luz).
 *
 * Rollback HONESTO: um app comum nao consegue reinstalar sozinho um APK
 * anterior (sem permissao de instalador/root). O que da pra fazer aqui:
 * registrar "subiu bem" por versao e, se detectar crash loop, gravar o
 * pedido de rollback nas prefs + log. Quem executa o rollback e o script
 * no PC (adb install -r -d com o APK anterior guardado), como ja descrito
 * em Atualizacao.java. Nada aqui finge rollback automatico no aparelho.
 *
 * Log: filesDir/logs/watchdog.log, rotacao em 256 KB, guarda 3 arquivos
 * (watchdog.log, .1, .2). Sem segredos: so eventos/versoes/erros curtos.
 */
final class Watchdog {
    private Watchdog() {}

    static final long LOG_MAX_BYTES = 256 * 1024;
    static final int LOG_GUARDAR = 3;
    static final int CRASH_LOOP_INICIOS = 5;          // inicios...
    static final long CRASH_LOOP_JANELA_MS = 10 * 60 * 1000L; // ...em 10 min

    /** Resultado do autoteste; ok=false lista o que falhou. */
    static final class Resultado {
        boolean ok = true;
        final List<String> falhas = new ArrayList<>();
        boolean crashLoop = false;
        long versionCode = -1;
        String versionName = "";
    }

    /**
     * Chamado na abertura (via Atualizacao.autoteste). Registra o inicio,
     * roda o autoteste e marca a versao como boa se passar.
     */
    static synchronized Resultado aoIniciar(Context ctx) {
        Resultado r = new Resultado();
        try {
            SharedPreferences p = ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE);
            PackageInfo pi = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            r.versionCode = pi.getLongVersionCode();
            r.versionName = pi.versionName == null ? "" : pi.versionName;

            // --- deteccao de crash loop (inicios recentes) ---
            long agora = System.currentTimeMillis();
            List<Long> inicios = lerInicios(p.getString("watchdog_inicios", ""));
            inicios = filtrarJanela(inicios, agora, CRASH_LOOP_JANELA_MS);
            inicios.add(agora);
            r.crashLoop = inicios.size() >= CRASH_LOOP_INICIOS;

            // --- autoteste ---
            // 1) prefs gravaveis (le de volta o que escreveu)
            p.edit().putLong("watchdog_autoteste_probe", agora).commit();
            if (p.getLong("watchdog_autoteste_probe", -1) != agora) {
                r.ok = false; r.falhas.add("prefs nao gravam");
            }
            // 2) armazenamento interno acessivel e com folga minima
            File dir = ctx.getFilesDir();
            if (dir == null || !dir.canWrite()) {
                r.ok = false; r.falhas.add("filesDir nao gravavel");
            } else if (dir.getUsableSpace() < 5 * 1024 * 1024L) {
                r.ok = false; r.falhas.add("menos de 5 MB livres");
            }
            // 3) versao legivel
            if (r.versionCode <= 0) { r.ok = false; r.falhas.add("versionCode invalido"); }

            SharedPreferences.Editor ed = p.edit()
                    .putString("watchdog_inicios", juntarInicios(inicios))
                    .putBoolean("watchdog_crash_loop", r.crashLoop)
                    .putLong("watchdog_ultimo_inicio", agora);
            if (r.ok && !r.crashLoop) {
                ed.putLong("watchdog_versao_boa_code", r.versionCode)
                  .putString("watchdog_versao_boa_name", r.versionName)
                  .putBoolean("watchdog_pedido_rollback", false);
            }
            if (r.crashLoop) {
                // Nao executa rollback (impossivel sem instalador); pede.
                ed.putBoolean("watchdog_pedido_rollback", true);
            }
            ed.apply();

            registrar(ctx, "inicio versao=" + r.versionName + " code=" + r.versionCode
                    + " autoteste=" + (r.ok ? "OK" : "FALHOU " + r.falhas)
                    + (r.crashLoop ? " CRASH-LOOP pedido-rollback=sim" : ""));
            Log.i("UltronWatchdog", "autoteste " + (r.ok ? "OK" : "FALHOU " + r.falhas)
                    + " crashLoop=" + r.crashLoop);
        } catch (Exception e) {
            r.ok = false;
            r.falhas.add(String.valueOf(e.getMessage()));
            try { registrar(ctx, "watchdog erro: " + e.getMessage()); } catch (Exception ignored) {}
            Log.e("UltronWatchdog", "erro: " + e.getMessage());
        }
        return r;
    }

    /** Marca um inicio como estavel (ex.: apos 60 s sem cair): limpa a janela. */
    static synchronized void marcarEstavel(Context ctx) {
        try {
            ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE).edit()
                    .putString("watchdog_inicios", "")
                    .putBoolean("watchdog_crash_loop", false)
                    .apply();
            registrar(ctx, "estavel");
        } catch (Exception ignored) {}
    }

    static boolean pedidoRollback(Context ctx) {
        return ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE)
                .getBoolean("watchdog_pedido_rollback", false);
    }

    // ------------------------------------------------------------------
    // Log rotativo
    // ------------------------------------------------------------------
    static synchronized void registrar(Context ctx, String evento) {
        try {
            File dir = new File(ctx.getFilesDir(), "logs");
            if (!dir.exists()) dir.mkdirs();
            File log = new File(dir, "watchdog.log");
            if (log.exists() && log.length() >= LOG_MAX_BYTES) rotacionar(dir);
            String linha = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                    .format(new Date()) + " " + evento + "\n";
            try (FileWriter w = new FileWriter(log, true)) { w.write(linha); }
        } catch (Exception e) {
            Log.w("UltronWatchdog", "log falhou: " + e.getMessage());
        }
    }

    /** watchdog.log -> .1 -> .2 ; o mais velho some. */
    static void rotacionar(File dir) {
        for (int i = LOG_GUARDAR - 1; i >= 1; i--) {
            File de = new File(dir, i == 1 ? "watchdog.log" : "watchdog.log." + (i - 1));
            File para = new File(dir, "watchdog.log." + i);
            if (para.exists()) para.delete();
            if (de.exists()) de.renameTo(para);
        }
    }

    /** Ultimas N linhas do log atual (p/ diagnostico; sem segredos). */
    static List<String> ultimasLinhas(Context ctx, int n) {
        List<String> out = new ArrayList<>();
        try {
            File log = new File(new File(ctx.getFilesDir(), "logs"), "watchdog.log");
            if (!log.exists()) return out;
            List<String> todas = new ArrayList<>();
            try (java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.FileReader(log))) {
                String l;
                while ((l = br.readLine()) != null) todas.add(l);
            }
            int de = Math.max(0, todas.size() - n);
            out.addAll(todas.subList(de, todas.size()));
        } catch (Exception ignored) {}
        return out;
    }

    // ------------------------------------------------------------------
    // Puros (testaveis a seco; espelho em testes-secos/teste_watchdog.py)
    // ------------------------------------------------------------------
    static List<Long> lerInicios(String csv) {
        List<Long> out = new ArrayList<>();
        if (csv == null || csv.isEmpty()) return out;
        for (String s : csv.split(",")) {
            try { out.add(Long.parseLong(s.trim())); } catch (Exception ignored) {}
        }
        return out;
    }

    static List<Long> filtrarJanela(List<Long> inicios, long agora, long janelaMs) {
        List<Long> out = new ArrayList<>();
        for (Long t : inicios) if (agora - t <= janelaMs) out.add(t);
        return out;
    }

    static String juntarInicios(List<Long> inicios) {
        StringBuilder s = new StringBuilder();
        for (Long t : inicios) {
            if (s.length() > 0) s.append(',');
            s.append(t);
        }
        return s.toString();
    }

    static boolean ehCrashLoop(List<Long> inicios, long agora) {
        return filtrarJanela(inicios, agora, CRASH_LOOP_JANELA_MS).size()
                >= CRASH_LOOP_INICIOS;
    }
}
