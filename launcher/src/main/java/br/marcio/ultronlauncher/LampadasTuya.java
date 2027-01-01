package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Item 21: lampadas Tuya por protocolo LOCAL (LAN, TCP 6668, v3.3),
 * sem nuvem e sem PC. Precisa device_id + local_key de cada lampada
 * (provisionamento 1x, ver tela Lampadas). Chaves so nas prefs dela,
 * nunca em log. DPs comuns de lampada: 20 liga/desliga, 21 modo,
 * 22 brilho (10-1000), 23 temperatura, 24 cor.
 */
public class LampadasTuya {
    static final String TAG = "UltronTuya";
    static final String[] COMODOS = {"quarto", "banheiro", "cozinha"};

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static boolean configurada(Context c, String comodo) {
        SharedPreferences p = prefs(c);
        return !p.getString("tuya_" + comodo + "_id", "").isEmpty()
                && !p.getString("tuya_" + comodo + "_key", "").isEmpty();
    }

    static String resumo(Context c) {
        StringBuilder sb = new StringBuilder();
        for (String comodo : COMODOS) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(comodo).append(configurada(c, comodo)
                    ? " ✓" : " (sem chave)");
        }
        return sb.toString();
    }

    // ---------- descoberta LAN (UDP 6666/6667) ----------
    private static final Object TRAVA_DESCOBERTA = new Object();

    /** Escuta broadcasts Tuya por ~6s nas duas portas ao mesmo tempo;
     *  devolve gwId -> ip (sem chaves). 6666 = JSON puro (antigo);
     *  6667 = cifrado AES-ECB com chave publica conhecida do broadcast
     *  (md5 de "yGAdlopoPVldABfn"), provado na rede dele 21:36:
     *  3 aparelhos 3.3 em .15/.18/.3. Sincronizado + REUSEADDR: chamadas
     *  simultaneas (hub quarto+banheiro) batiam EADDRINUSE e o IP nunca
     *  salvava -> estado tentava localhost (21:33). */
    static Map<String, String> descobrir() {
        synchronized (TRAVA_DESCOBERTA) {
            Map<String, String> achados = new LinkedHashMap<>();
            java.util.List<Thread> threads = new java.util.ArrayList<>();
            for (int porta : new int[]{6666, 6667}) {
                Thread t = new Thread(() -> escutar(porta, achados));
                t.start();
                threads.add(t);
            }
            for (Thread t : threads) {
                try { t.join(7000); } catch (Exception ignored) { }
            }
            android.util.Log.i(TAG, "descoberta: " + achados.size()
                    + " aparelho(s)");
            return achados;
        }
    }

    private static void escutar(int porta, Map<String, String> achados) {
        try (DatagramSocket s = new DatagramSocket(null)) {
            s.setReuseAddress(true);
            s.setBroadcast(true);
            s.bind(new java.net.InetSocketAddress(porta));
            s.setSoTimeout(1000);
            long fim = System.currentTimeMillis() + 6000;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < fim) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                try { s.receive(pkt); } catch (Exception e) { continue; }
                JSONObject j = lerBroadcast(pkt.getData(), pkt.getLength());
                if (j == null) continue;
                String id = j.optString("gwId", j.optString("devId", ""));
                String ip = j.optString("ip",
                        pkt.getAddress().getHostAddress());
                if (!id.isEmpty()) {
                    synchronized (achados) { achados.put(id, ip); }
                }
            }
        } catch (Exception e) {
            android.util.Log.i(TAG, "descoberta " + porta + ": " + e);
        }
    }

    private static JSONObject lerBroadcast(byte[] dados, int tam) {
        String txt = new String(dados, 0, tam, StandardCharsets.UTF_8);
        int ini = txt.indexOf('{');
        if (ini >= 0) {
            try { return new JSONObject(txt.substring(ini)); }
            catch (Exception ignored) { }
        }
        // 6667 cifrado: framing 55aa, payload cifrado de 20 ate tam-8.
        try {
            byte[] chave = java.security.MessageDigest.getInstance("MD5")
                    .digest("yGAdlopoPVldABfn".getBytes(StandardCharsets.UTF_8));
            Cipher ci = Cipher.getInstance("AES/ECB/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, new SecretKeySpec(chave, "AES"));
            byte[] corpo = java.util.Arrays.copyOfRange(dados, 20, tam - 8);
            if (corpo.length % 16 != 0) return null;
            String claro = new String(ci.doFinal(corpo),
                    StandardCharsets.UTF_8);
            int k = claro.indexOf('{');
            int f = claro.lastIndexOf('}');
            if (k < 0 || f <= k) return null;
            return new JSONObject(claro.substring(k, f + 1));
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- protocolo local 3.3 ----------
    private static byte[] aes(byte[] dados, String chave, int modo)
            throws Exception {
        Cipher ci = Cipher.getInstance("AES/ECB/PKCS5Padding");
        ci.init(modo, new SecretKeySpec(
                chave.getBytes(StandardCharsets.UTF_8), "AES"));
        return ci.doFinal(dados);
    }

    private static byte[] pacote(int cmd, byte[] payload) {
        int total = 16 + payload.length + 8;
        byte[] out = new byte[total];
        put32(out, 0, 0x000055aa);
        put32(out, 4, 1); // seq
        put32(out, 8, cmd);
        put32(out, 12, payload.length + 8);
        System.arraycopy(payload, 0, out, 16, payload.length);
        CRC32 crc = new CRC32();
        crc.update(out, 0, 16 + payload.length);
        put32(out, 16 + payload.length, (int) crc.getValue());
        put32(out, 20 + payload.length, 0x0000aa55);
        return out;
    }

    private static void put32(byte[] b, int off, int v) {
        b[off] = (byte) (v >>> 24); b[off + 1] = (byte) (v >>> 16);
        b[off + 2] = (byte) (v >>> 8); b[off + 3] = (byte) v;
    }

    private static int get32(byte[] b, int off) {
        return ((b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16)
                | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
    }

    /** Envia comando e tenta ler resposta; devolve dps JSON ou null. */
    private static JSONObject enviar(Context c, String comodo, int cmd,
                                     JSONObject corpo, boolean cabecalhoVersao)
            throws Exception {
        return enviar(c, comodo, cmd, corpo, cabecalhoVersao, false);
    }
    private static JSONObject enviar(Context c, String comodo, int cmd,
                                     JSONObject corpo, boolean cabecalhoVersao,
                                     boolean jaRedescobriu)
            throws Exception {
        SharedPreferences p = prefs(c);
        String id = p.getString("tuya_" + comodo + "_id", "");
        String key = p.getString("tuya_" + comodo + "_key", "");
        String ip = p.getString("tuya_" + comodo + "_ip", "");
        if (ip.isEmpty()) { // descobre e salva o IP sozinho
            String achado = descobrir().get(id);
            if (achado != null) {
                ip = achado;
                p.edit().putString("tuya_" + comodo + "_ip", ip).apply();
            }
        }
        byte[] cifrado = aes(corpo.toString().getBytes(StandardCharsets.UTF_8),
                key, Cipher.ENCRYPT_MODE);
        byte[] payload = cifrado;
        if (cabecalhoVersao) {
            byte[] cab = new byte[15];
            System.arraycopy("3.3".getBytes(StandardCharsets.UTF_8), 0, cab, 0, 3);
            payload = new byte[15 + cifrado.length];
            System.arraycopy(cab, 0, payload, 0, 15);
            System.arraycopy(cifrado, 0, payload, 15, cifrado.length);
        }
        try (Socket s = new Socket()) {
            try {
                s.connect(new InetSocketAddress(ip, 6668), 1500);
            } catch (Exception e) {
                // IP velho pos-apagao/DHCP: redescobre 1x e tenta de novo
                if (jaRedescobriu) throw e;
                String achado = descobrir().get(id);
                if (achado == null || achado.equals(ip)) throw e;
                p.edit().putString("tuya_" + comodo + "_ip", achado).apply();
                return enviar(c, comodo, cmd, corpo, cabecalhoVersao, true);
            }
            s.setSoTimeout(2500);
            OutputStream out = s.getOutputStream();
            out.write(pacote(cmd, payload));
            out.flush();
            InputStream in = s.getInputStream();
            byte[] head = ler(in, 16);
            if (head == null) return null;
            int tam = get32(head, 12);
            if (tam < 8 || tam > 65536) return null;
            byte[] resto = ler(in, tam);
            if (resto == null) return null;
            int ret = get32(resto, 0);
            int ini = 4, fim = tam - 8;
            if (fim <= ini) return new JSONObject().put("_ret", ret);
            byte[] dados = new byte[fim - ini];
            System.arraycopy(resto, ini, dados, 0, dados.length);
            // resposta 3.3 pode vir com cabecalho de versao
            if (dados.length > 15 && dados[0] == '3' && dados[1] == '.') {
                byte[] tmp = new byte[dados.length - 15];
                System.arraycopy(dados, 15, tmp, 0, tmp.length);
                dados = tmp;
            }
            try {
                byte[] claro = aes(dados, key, Cipher.DECRYPT_MODE);
                return new JSONObject(new String(claro, StandardCharsets.UTF_8));
            } catch (Exception e) {
                return new JSONObject().put("_ret", ret);
            }
        }
    }

    private static byte[] ler(InputStream in, int n) throws Exception {
        byte[] b = new byte[n];
        int lidos = 0;
        while (lidos < n) {
            int r = in.read(b, lidos, n - lidos);
            if (r < 0) return null;
            lidos += r;
        }
        return b;
    }

    static String estado(Context c, String comodo) {
        if (!configurada(c, comodo))
            return "Luz do " + comodo + ": sem chave ainda (tela LÂMPADAS).";
        try {
            String id = prefs(c).getString("tuya_" + comodo + "_id", "");
            JSONObject corpo = new JSONObject().put("gwId", id).put("devId", id);
            JSONObject r = enviar(c, comodo, 10, corpo, false);
            if (r == null) return "Luz do " + comodo + ": sem resposta na rede.";
            JSONObject dps = r.optJSONObject("dps");
            if (dps == null) return "Luz do " + comodo + ": respondeu ("
                    + r.toString().length() + " bytes), estado nao lido.";
            boolean ligada = dps.optBoolean("20", false);
            int brilho = dps.optInt("22", -1);
            return "Luz do " + comodo + ": " + (ligada ? "LIGADA" : "desligada")
                    + (brilho >= 0 ? ", brilho " + Math.round(brilho / 10f) + "%" : "")
                    + ".";
        } catch (Exception e) {
            return "Luz do " + comodo + ": erro " + e.getMessage();
        }
    }

    /** true/false = estado real lido; null = nao leu/sem chave. */
    static Boolean estadoLigada(Context c, String comodo) {
        if (!configurada(c, comodo)) return null;
        try {
            String id = prefs(c).getString("tuya_" + comodo + "_id", "");
            JSONObject corpo = new JSONObject().put("gwId", id).put("devId", id);
            JSONObject r = enviar(c, comodo, 10, corpo, false);
            if (r == null) return null;
            JSONObject dps = r.optJSONObject("dps");
            if (dps == null || !dps.has("20")) return null;
            return dps.optBoolean("20", false);
        } catch (Exception e) { return null; }
    }

    /**
     * Envio bruto (sem confirmacao). null = enviado e respondido;
     * texto = problema/sem confirmacao. Confirmacao real (item 39)
     * fica em ligar/brilho/cor/branco, que leem os DPs de volta.
     */
    static String controlarBruto(Context c, String comodo, JSONObject dps) {
        return controlarBruto(c, comodo, dps, null);
    }

    static String controlarBruto(Context c, String comodo, JSONObject dps,
                                 String chaveCoalesce) {
        if (!configurada(c, comodo))
            return "Luz do " + comodo + ": sem chave ainda — abre a tela "
                    + "LÂMPADAS e provisiona pelo QR.";
        // Via FilaCasa (item 40): serializa escritas (Tuya aceita 1
        // conexao por vez) e repete com backoff — set de DP e
        // idempotente. chaveCoalesce: slider de brilho/cor vale o ultimo.
        try {
            FilaCasa.unica().executarEAguardar("luz " + comodo, true,
                    chaveCoalesce, () -> {
                        String id = prefs(c).getString(
                                "tuya_" + comodo + "_id", "");
                        JSONObject corpo = new JSONObject()
                                .put("devId", id).put("uid", id)
                                .put("t", System.currentTimeMillis() / 1000)
                                .put("dps", dps);
                        JSONObject r = enviar(c, comodo, 7, corpo, true);
                        if (r == null)
                            throw new Exception("sem resposta ao comando");
                        return "ok";
                    });
            return null;
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            return m.startsWith("sem resposta") ? m : "erro " + m;
        }
    }

    static String controlar(Context c, String comodo, JSONObject dps) {
        String r = controlarBruto(c, comodo, dps);
        if (r == null) return "Luz do " + comodo + ": comando aceito.";
        if (r.contains("sem chave") || r.startsWith("erro")) return r;
        return "Luz do " + comodo + ": comando enviado, "
                + "sem confirmacao (confere visualmente).";
    }

    private static void exigirEnvio(String r) throws Exception {
        if (r != null) throw new Exception(r);
    }

    static String ligar(Context c, String comodo, boolean liga) {
        ConfirmacaoEstado.Resultado<Boolean> r =
                ConfirmacaoEstado.luz(c, comodo, liga, null);
        switch (r.desfecho) {
            case CONFIRMADO:
                return "Luz do " + comodo + ": " + (liga ? "LIGADA" : "desligada")
                        + " (confirmado).";
            case DIVERGENTE:
                return "Pedi " + (liga ? "ligar" : "desligar") + " a luz do "
                        + comodo + ", mas ela continua "
                        + (Boolean.TRUE.equals(r.real) ? "ligada" : "desligada") + ".";
            case SEM_LEITURA:
                return "Luz do " + comodo + ": comando enviado, "
                        + "sem confirmacao de leitura.";
            default:
                return "Luz do " + comodo + ": " + r.erro;
        }
    }

    static String brilho(Context c, String comodo, int pct) {
        final int v = Math.max(10, Math.min(1000, pct * 10));
        ConfirmacaoEstado.Resultado<Integer> r = ConfirmacaoEstado.executar(v,
                () -> exigirEnvio(controlarBruto(c, comodo, new JSONObject()
                        .put("20", true).put("21", "white").put("22", v),
                        "tuya-" + comodo + "-brilho")),
                () -> {
                    JSONObject dps = dps(c, comodo);
                    if (dps == null || !dps.has("22")) return null;
                    // tolerancia de arredondamento da lampada
                    int lido = dps.optInt("22", -1);
                    return Math.abs(lido - v) <= 20 ? v : lido;
                },
                ConfirmacaoEstado.ESPERAS_LAN, null);
        switch (r.desfecho) {
            case CONFIRMADO:
                return "Luz do " + comodo + ": brilho " + pct + "% (confirmado).";
            case DIVERGENTE:
                return "Pedi brilho " + pct + "% na luz do " + comodo
                        + ", mas o lido e " + Math.round(r.real / 10f) + "%.";
            case SEM_LEITURA:
                return "Luz do " + comodo + ": brilho enviado, "
                        + "sem confirmacao de leitura.";
            default:
                return "Luz do " + comodo + ": " + r.erro;
        }
    }

    static String cor(Context c, String comodo, String hexHsv) {
        ConfirmacaoEstado.Resultado<String> r = ConfirmacaoEstado.executar(
                "colour",
                () -> exigirEnvio(controlarBruto(c, comodo, new JSONObject()
                        .put("20", true).put("21", "colour").put("24", hexHsv),
                        "tuya-" + comodo + "-cor")),
                () -> {
                    JSONObject dps = dps(c, comodo);
                    return dps != null && dps.has("21")
                            ? dps.optString("21", "") : null;
                },
                ConfirmacaoEstado.ESPERAS_LAN, null);
        switch (r.desfecho) {
            case CONFIRMADO:
                return "Luz do " + comodo + ": cor aplicada (confirmado).";
            case DIVERGENTE:
                return "Pedi cor na luz do " + comodo
                        + ", mas o modo lido e " + r.real + ".";
            case SEM_LEITURA:
                return "Luz do " + comodo + ": cor enviada, "
                        + "sem confirmacao de leitura.";
            default:
                return "Luz do " + comodo + ": " + r.erro;
        }
    }


    /** DPS crus (sem chave) p/ detalhe: 20 liga,21 modo,22 brilho,24 cor. */
    static JSONObject dps(Context c,String comodo){
        if(!configurada(c,comodo))return null;
        try{ String id=prefs(c).getString("tuya_"+comodo+"_id","");
            JSONObject r=enviar(c,comodo,10,new JSONObject().put("gwId",id).put("devId",id),false);
            return r!=null?r.optJSONObject("dps"):null;
        }catch(Exception e){return null;}
    }
    static String corMatiz(Context c,String comodo,int matizGraus){
        int h=Math.max(0,Math.min(360,matizGraus));
        return cor(c,comodo,String.format("%04x03e803e8",h));
    }
    static String branco(Context c,String comodo){
        ConfirmacaoEstado.Resultado<String> r = ConfirmacaoEstado.executar(
                "white",
                () -> exigirEnvio(controlarBruto(c, comodo,
                        new JSONObject().put("20", true).put("21", "white"))),
                () -> {
                    JSONObject dps = dps(c, comodo);
                    return dps != null && dps.has("21")
                            ? dps.optString("21", "") : null;
                },
                ConfirmacaoEstado.ESPERAS_LAN, null);
        switch (r.desfecho) {
            case CONFIRMADO:
                return "Luz do " + comodo + ": branco (confirmado).";
            case DIVERGENTE:
                return "Pedi branco na luz do " + comodo
                        + ", mas o modo lido e " + r.real + ".";
            case SEM_LEITURA:
                return "Luz do " + comodo + ": branco enviado, "
                        + "sem confirmacao de leitura.";
            default:
                return "Luz do " + comodo + ": " + r.erro;
        }
    }

    /** Voz local; null = nao e comando de luz. */
    static String comandoVoz(Context c, String msg) {
        if (msg == null) return null;
        String m = msg.toLowerCase(java.util.Locale.ROOT);
        String comodo = null;
        for (String x : COMODOS) if (m.contains(x)) comodo = x;
        boolean luz = m.contains("luz") || m.contains("lampada")
                || m.contains("lâmpada");
        if (comodo == null || !luz) return null;
        if (m.contains("apaga") || m.contains("desliga"))
            return ligar(c, comodo, false);
        if (m.contains("acende") || m.contains("liga"))
            return ligar(c, comodo, true);
        java.util.regex.Matcher pct = java.util.regex.Pattern
                .compile("(\\d{1,3})\\s*(%|por cento)").matcher(m);
        if (pct.find()) return brilho(c, comodo,
                Integer.parseInt(pct.group(1)));
        if (m.contains("estado") || m.contains("ta ligada")
                || m.contains("tá ligada")) return estado(c, comodo);
        return null;
    }
}
