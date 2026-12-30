package br.marcio.ultronlauncher;

import android.app.ActivityManager;
import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/**
 * Item 49 - Saude do aparelho: temperatura do chip, Wi-Fi (RSSI),
 * armazenamento, uptime e RAM. So leitura, sem tela nova neste lote
 * (chip no painel fica p/ integracao na Main, fora do escopo).
 *
 * Honesto sobre limites no Echo/LineageOS:
 * - temperatura vem de /sys/class/thermal/thermal_zone* /temp; se o
 *   kernel nao expuser, retorna NaN (nunca inventa);
 * - RSSI via WifiManager pode exigir ACCESS_WIFI_STATE (nao esta no
 *   manifest hoje): sem permissao retorna null e o resto segue.
 */
final class SaudeAparelho {
    private SaudeAparelho() {}

    static final class Saude {
        double chipC = Double.NaN;
        String zonaTermica = "";
        Integer wifiRssiDbm = null;
        String wifiSsid = "";
        long armazenamentoLivreBytes = -1;
        long armazenamentoTotalBytes = -1;
        long uptimeMs = -1;
        long ramLivreBytes = -1;
        long ramTotalBytes = -1;

        int armazenamentoUsoPct() {
            if (armazenamentoTotalBytes <= 0 || armazenamentoLivreBytes < 0) return -1;
            return (int) Math.round(100.0 * (armazenamentoTotalBytes
                    - armazenamentoLivreBytes) / armazenamentoTotalBytes);
        }

        /** Uma linha p/ chip/painel: "chip 54°C · Wi-Fi -52 dBm · disco 61% · ligado ha 3d 4h". */
        String resumo() {
            StringBuilder s = new StringBuilder();
            if (!Double.isNaN(chipC)) s.append(String.format("chip %.0f°C", chipC));
            if (wifiRssiDbm != null) {
                if (s.length() > 0) s.append(" · ");
                s.append("Wi-Fi ").append(wifiRssiDbm).append(" dBm");
            }
            int uso = armazenamentoUsoPct();
            if (uso >= 0) {
                if (s.length() > 0) s.append(" · ");
                s.append("disco ").append(uso).append('%');
            }
            if (uptimeMs >= 0) {
                if (s.length() > 0) s.append(" · ");
                s.append("ligado ha ").append(formatarUptime(uptimeMs));
            }
            return s.length() == 0 ? "saude indisponivel" : s.toString();
        }

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                if (!Double.isNaN(chipC)) o.put("chip_c", chipC);
                if (!zonaTermica.isEmpty()) o.put("zona_termica", zonaTermica);
                if (wifiRssiDbm != null) o.put("wifi_rssi_dbm", wifiRssiDbm);
                if (!wifiSsid.isEmpty()) o.put("wifi_ssid", wifiSsid);
                o.put("armazenamento_livre_bytes", armazenamentoLivreBytes);
                o.put("armazenamento_total_bytes", armazenamentoTotalBytes);
                o.put("armazenamento_uso_pct", armazenamentoUsoPct());
                o.put("uptime_ms", uptimeMs);
                o.put("ram_livre_bytes", ramLivreBytes);
                o.put("ram_total_bytes", ramTotalBytes);
                o.put("modelo", Build.MODEL);
                o.put("android", Build.VERSION.RELEASE);
            } catch (Exception ignored) {}
            return o;
        }
    }

    static Saude ler(Context ctx) {
        Saude s = new Saude();
        lerTemperatura(s);
        lerWifi(ctx, s);
        try {
            StatFs st = new StatFs(Environment.getDataDirectory().getPath());
            s.armazenamentoLivreBytes = st.getAvailableBytes();
            s.armazenamentoTotalBytes = st.getTotalBytes();
        } catch (Exception e) {
            Log.w("SaudeAparelho", "StatFs: " + e.getMessage());
        }
        s.uptimeMs = SystemClock.elapsedRealtime();
        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                s.ramLivreBytes = mi.availMem;
                s.ramTotalBytes = mi.totalMem;
            }
        } catch (Exception ignored) {}
        return s;
    }

    private static void lerTemperatura(Saude s) {
        try {
            File base = new File("/sys/class/thermal");
            File[] zonas = base.listFiles((d, n) -> n.startsWith("thermal_zone"));
            if (zonas == null) return;
            double maior = Double.NaN;
            String zonaMaior = "";
            for (File z : zonas) {
                String tipo = lerLinha(new File(z, "type"));
                String bruto = lerLinha(new File(z, "temp"));
                if (bruto == null) continue;
                double c = normalizarTemp(bruto);
                if (Double.isNaN(c)) continue;
                // Prefere zona de CPU/SoC; senao fica com a maior leitura.
                boolean cpu = tipo != null && (tipo.toLowerCase().contains("cpu")
                        || tipo.toLowerCase().contains("soc")
                        || tipo.toLowerCase().contains("mtk")
                        || tipo.toLowerCase().contains("ap"));
                if (cpu) { s.chipC = c; s.zonaTermica = tipo; return; }
                if (Double.isNaN(maior) || c > maior) { maior = c; zonaMaior = tipo == null ? z.getName() : tipo; }
            }
            s.chipC = maior;
            s.zonaTermica = zonaMaior;
        } catch (Exception e) {
            Log.w("SaudeAparelho", "temperatura: " + e.getMessage());
        }
    }

    private static void lerWifi(Context ctx, Saude s) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return;
            WifiInfo info = wm.getConnectionInfo();
            if (info == null) return;
            int rssi = info.getRssi();
            // -127 e o "sem leitura" classico do Android.
            if (rssi != -127 && rssi != 0) s.wifiRssiDbm = rssi;
            String ssid = info.getSSID();
            if (ssid != null) s.wifiSsid = ssid.replace("\"", "");
        } catch (SecurityException e) {
            Log.w("SaudeAparelho", "Wi-Fi sem permissao ACCESS_WIFI_STATE");
        } catch (Exception e) {
            Log.w("SaudeAparelho", "Wi-Fi: " + e.getMessage());
        }
    }

    private static String lerLinha(File f) {
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String l = br.readLine();
            return l == null ? null : l.trim();
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Puros (espelho em testes-secos/teste_saude.py)
    // ------------------------------------------------------------------

    /** Kernel expoe em mili-graus (54321) ou graus (54); normaliza p/ °C. */
    static double normalizarTemp(String bruto) {
        try {
            double v = Double.parseDouble(bruto.trim());
            if (v > 1000) v = v / 1000.0;      // mili-°C
            else if (v > 200) v = v / 10.0;    // deci-°C (raro)
            if (v < -20 || v > 130) return Double.NaN; // fora do plausivel
            return v;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    static String formatarUptime(long ms) {
        long seg = ms / 1000;
        long dias = seg / 86400;
        long horas = (seg % 86400) / 3600;
        long min = (seg % 3600) / 60;
        if (dias > 0) return dias + "d " + horas + "h";
        if (horas > 0) return horas + "h " + min + "min";
        return min + "min";
    }

    /** Nivel 0-4 do sinal a partir do RSSI (p/ icone/chip). */
    static int nivelWifi(int rssiDbm) {
        if (rssiDbm >= -50) return 4;
        if (rssiDbm >= -60) return 3;
        if (rssiDbm >= -70) return 2;
        if (rssiDbm >= -80) return 1;
        return 0;
    }
}
