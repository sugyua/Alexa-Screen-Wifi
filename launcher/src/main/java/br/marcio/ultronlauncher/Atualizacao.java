package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.util.Log;

/**
 * Autoteste pos-atualizacao (item 15): assinatura fixa permite atualizar
 * por cima sem desinstalar. Ao abrir, registra a versao que subiu bem;
 * o script de update no PC le esse registro (logcat/prefs) e, se a
 * versao nova nao registrar em ate X segundos, volta o APK anterior
 * guardado (rollback via adb install -r -d). Sem som, sem tela nova.
 */
final class Atualizacao {
    private Atualizacao() {}

    static void autoteste(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0);
            long code = pi.getLongVersionCode();
            SharedPreferences p = ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE);
            long anterior = p.getLong("autoteste_version_code", -1);
            p.edit()
                    .putLong("autoteste_version_code", code)
                    .putString("autoteste_version_name", pi.versionName)
                    .putLong("autoteste_quando", System.currentTimeMillis())
                    .apply();
            Log.i("UltronUpdate", "autoteste OK versao=" + pi.versionName
                    + " code=" + code + " anterior=" + anterior);
            // Item 8: watchdog (autoteste estendido + crash loop + log
            // rotativo). Isolado em try proprio: nunca derruba a abertura.
            try {
                Watchdog.aoIniciar(ctx);
            } catch (Exception e) {
                Log.w("UltronUpdate", "watchdog falhou: " + e.getMessage());
            }
        } catch (Exception e) {
            Log.e("UltronUpdate", "autoteste falhou: " + e.getMessage());
        }
    }
}
