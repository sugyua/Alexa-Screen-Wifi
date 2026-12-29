package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Item 17: ligar/desligar o PC pela Echo.
 * LIGAR = magic packet Wake-on-LAN em broadcast UDP (porta 9), direto
 * da Echo, funciona com o PC desligado; o MAC fica salvo nas prefs
 * (aprendido do servidor em /api/pc/estado ou digitado na tela PC).
 * DESLIGAR = POST no servidor do PC com token local salvo nas prefs
 * (shutdown gracioso de 30s no PC, cancelavel). Sem som nenhum aqui.
 */
final class PcControl {
    static final String TAG = "UltronPc";

    private PcControl() { }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static String mac(Context c) {
        return prefs(c).getString("pc_mac", "").trim().toUpperCase();
    }

    static String pcUrl(Context c) {
        return prefs(c).getString("pc_url", "").trim().replaceAll("/$", "");
    }

    /** Estado: true se o servidor do PC responde; aprende o MAC de quebra. */
    static boolean pcLigado(Context c) {
        String pc = pcUrl(c);
        if (pc.isEmpty()) return false;
        try {
            HttpURLConnection con = (HttpURLConnection)
                    new URL(pc + "/api/pc/estado").openConnection();
            con.setConnectTimeout(2500);
            con.setReadTimeout(2500);
            if (con.getResponseCode() != 200) return false;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    con.getInputStream(), StandardCharsets.UTF_8))) {
                String l;
                while ((l = r.readLine()) != null) sb.append(l);
            }
            JSONObject j = new JSONObject(sb.toString());
            String mac = j.optString("mac", "").trim().toUpperCase();
            if (mac.matches("([0-9A-F]{2}:){5}[0-9A-F]{2}")
                    && !mac.equals(mac(c))) {
                prefs(c).edit().putString("pc_mac", mac).apply();
                Log.i(TAG, "MAC do PC aprendido do servidor e salvo");
            }
            return j.optBoolean("ok", false);
        } catch (Exception e) {
            return false;
        }
    }

    /** Magic packet: 6x 0xFF + MAC repetido 16x, broadcast :9, 3 rodadas. */
    static String ligar(Context c) {
        String mac = mac(c);
        byte[] macBytes = parseMac(mac);
        if (macBytes == null) {
            return "Sem MAC do PC salvo. Liga o PC uma vez e abre esta tela "
                    + "pra eu aprender, ou digita o MAC aqui.";
        }
        byte[] pacote = new byte[102];
        for (int i = 0; i < 6; i++) pacote[i] = (byte) 0xFF;
        for (int i = 6; i < 102; i++) pacote[i] = macBytes[(i - 6) % 6];
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            // broadcast + unicast direto no IP do PC, portas 9 e 7:
            // alguns roteadores/placas so acordam num dos caminhos
            String host = null;
            try { host = new URL(pcUrl(c)).getHost(); } catch (Exception ignored) { }
            String[] destinos = {"255.255.255.255", broadcastDaRede(c), host};
            for (int rodada = 0; rodada < 3; rodada++) {
                for (String destino : destinos) {
                    if (destino == null) continue;
                    for (int porta : new int[]{9, 7}) {
                        socket.send(new DatagramPacket(pacote, pacote.length,
                                InetAddress.getByName(destino), porta));
                    }
                }
                Thread.sleep(300);
            }
            Log.i(TAG, "magic packet WoL enviado p/ " + mac
                    + " (broadcast :9, 3 rodadas)");
            return "Sinal de ligar enviado pro PC (" + mac + "). "
                    + "Ele leva um tempo pra acordar.";
        } catch (Exception e) {
            Log.w(TAG, "WoL falhou: " + e);
            return "Não consegui enviar o sinal de ligar: " + e.getMessage();
        }
    }

    static String desligar(Context c, boolean cancelar) {
        String pc = pcUrl(c);
        String token = prefs(c).getString("pc_token", "").trim();
        if (pc.isEmpty()) return "Endereço do PC não configurado.";
        if (token.isEmpty()) {
            return "Sem token salvo nesta Echo. O token fica no arquivo "
                    + "pc-token.txt junto do servidor no PC; cola ele aqui uma vez.";
        }
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(pc
                    + (cancelar ? "/api/pc/cancelar-desligar" : "/api/pc/desligar"))
                    .openConnection();
            con.setRequestMethod("POST");
            con.setConnectTimeout(4000);
            con.setReadTimeout(6000);
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("X-Ultron-Token", token);
            try (OutputStream os = con.getOutputStream()) {
                os.write("{}".getBytes(StandardCharsets.UTF_8));
            }
            int codigo = con.getResponseCode();
            Log.i(TAG, (cancelar ? "cancelar desligar" : "desligar PC")
                    + " -> HTTP " + codigo);
            if (codigo == 200) {
                return cancelar ? "Desligamento cancelado no PC."
                        : "PC desligando em 30 segundos. Dá pra cancelar aqui.";
            }
            if (codigo == 401) return "Token recusado pelo PC. Confere o pc-token.txt.";
            return "O PC recusou (HTTP " + codigo + ").";
        } catch (Exception e) {
            return "PC não respondeu — já desligado ou servidor fora do ar.";
        }
    }

    /** Comando de voz/texto: devolve resposta ou null se nao for comando de PC. */
    static String comandoVoz(Context c, String msg) {
        if (msg == null) return null;
        String m = " " + msg.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-zà-ÿ0-9 ]", " ") + " ";
        boolean pc = m.contains(" pc ") || m.contains(" computador ")
                || m.contains("computador");
        if (!pc) return null;
        if (m.contains("desliga") || m.contains("desligar") || m.contains("apaga")) {
            return desligar(c, false);
        }
        if (m.contains("liga") || m.contains("ligar") || m.contains("acorda")
                || m.contains("acordar")) {
            return ligar(c);
        }
        return null;
    }

    private static byte[] parseMac(String mac) {
        String limpo = mac.replace(":", "").replace("-", "").trim();
        if (!limpo.matches("[0-9A-Fa-f]{12}")) return null;
        byte[] b = new byte[6];
        for (int i = 0; i < 6; i++) {
            b[i] = (byte) Integer.parseInt(limpo.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    private static String broadcastDaRede(Context c) {
        try {
            String host = new URL(pcUrl(c)).getHost();
            String[] p = host.split("\\.");
            if (p.length == 4) return p[0] + "." + p[1] + "." + p[2] + ".255";
        } catch (Exception ignored) { }
        return null;
    }
}
