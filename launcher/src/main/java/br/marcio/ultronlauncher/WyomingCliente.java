package br.marcio.ultronlauncher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Item 18: cliente Wyoming (protocolo do Home Assistant: JSONL + PCM
 * binario sobre TCP) p/ falar com o PC na LAN — faster-whisper (STT,
 * porta 10300) e Piper (TTS, porta 10200), ou o servidor.py nosso.
 * Java puro (sem Android/org.json) p/ teste seco.
 *
 * Wyoming NAO tem autenticacao nem criptografia: por isso este cliente
 * RECUSA endereco publico — so IP privado (10/172.16-31/192.168),
 * loopback ou nome .local. Nunca expor na internet.
 */
public final class WyomingCliente {
    public static final int PORTA_STT = 10300;
    public static final int PORTA_TTS = 10200;

    private final String host;
    private final int porta;
    private final int timeoutMs;

    public WyomingCliente(String host, int porta) { this(host, porta, 15000); }

    public WyomingCliente(String host, int porta, int timeoutMs) {
        if (!enderecoLocal(host))
            throw new IllegalArgumentException(
                    "Wyoming so na LAN (sem auth): recusado " + host);
        this.host = host; this.porta = porta; this.timeoutMs = timeoutMs;
    }

    /** True p/ IP privado/loopback/.local; falso p/ publico ou lixo. */
    public static boolean enderecoLocal(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.trim().toLowerCase(java.util.Locale.ROOT);
        if (h.endsWith(".local") || h.equals("localhost")) return true;
        String[] p = h.split("\\.");
        if (p.length != 4) return false;
        int[] o = new int[4];
        try {
            for (int i = 0; i < 4; i++) {
                o[i] = Integer.parseInt(p[i]);
                if (o[i] < 0 || o[i] > 255) return false;
            }
        } catch (NumberFormatException e) { return false; }
        return o[0] == 10 || o[0] == 127
                || (o[0] == 172 && o[1] >= 16 && o[1] <= 31)
                || (o[0] == 192 && o[1] == 168);
    }

    // ---------- enquadramento Wyoming ----------
    static String escaparJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
    }

    /** Evento sem payload: {"type":...,"data":{...}}\n */
    static byte[] evento(String tipo, String dataJson) {
        String linha = "{\"type\":\"" + tipo + "\""
                + (dataJson != null ? ",\"data\":" + dataJson : "") + "}\n";
        return linha.getBytes(StandardCharsets.UTF_8);
    }

    /** Evento com payload binario (audio-chunk). */
    static void escreverEvento(OutputStream out, String tipo,
                               String dataJson, byte[] payload, int n)
            throws Exception {
        StringBuilder sb = new StringBuilder("{\"type\":\"").append(tipo).append('"');
        if (dataJson != null) sb.append(",\"data\":").append(dataJson);
        if (payload != null) sb.append(",\"payload_length\":").append(n);
        sb.append("}\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        if (payload != null) out.write(payload, 0, n);
    }

    static final class Evento {
        String tipo, dataJson; byte[] payload;
    }

    /** Le 1 evento: linha JSON + data_length opcional + payload_length. */
    static Evento lerEvento(InputStream in) throws Exception {
        ByteArrayOutputStream linha = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1 && b != '\n') linha.write(b);
        if (linha.size() == 0) return null;
        String h = linha.toString("UTF-8");
        Evento e = new Evento();
        e.tipo = campoTexto(h, "type");
        int dataLen = campoInt(h, "data_length");
        int payloadLen = campoInt(h, "payload_length");
        if (dataLen > 0) {
            byte[] d = lerExato(in, dataLen);
            e.dataJson = new String(d, StandardCharsets.UTF_8);
        } else {
            int i = h.indexOf("\"data\":");
            e.dataJson = i >= 0 ? h.substring(i + 7, h.lastIndexOf('}')) : null;
        }
        if (payloadLen > 0) e.payload = lerExato(in, payloadLen);
        return e;
    }

    private static byte[] lerExato(InputStream in, int n) throws Exception {
        byte[] buf = new byte[n]; int lidos = 0;
        while (lidos < n) {
            int r = in.read(buf, lidos, n - lidos);
            if (r < 0) throw new java.io.EOFException("wyoming: fim no meio");
            lidos += r;
        }
        return buf;
    }

    static String campoTexto(String json, String campo) {
        if (json == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"" + campo + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                .matcher(json);
        if (!m.find()) return null;
        return m.group(1).replace("\\\"", "\"").replace("\\n", "\n")
                .replace("\\\\", "\\");
    }

    static int campoInt(String json, String campo) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"" + campo + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    // ---------- operacoes ----------
    private Socket conectar() throws Exception {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(
                InetAddress.getByName(host), porta), 3000);
        s.setSoTimeout(timeoutMs);
        return s;
    }

    /** describe -> info (JSON cru) ou null. Serve de "PC ligado?". */
    public String descrever() {
        try (Socket s = conectar()) {
            OutputStream out = s.getOutputStream();
            out.write(evento("describe", null)); out.flush();
            Evento e = lerEvento(new BufferedInputStream(s.getInputStream()));
            return e != null && "info".equals(e.tipo) ? e.dataJson : null;
        } catch (Exception e) { return null; }
    }

    /** STT: PCM16 16 kHz mono -> texto (null = falhou/PC fora). */
    public String transcrever(byte[] pcm16k, String idioma) {
        try (Socket s = conectar()) {
            OutputStream out = s.getOutputStream();
            InputStream in = new BufferedInputStream(s.getInputStream());
            escreverEvento(out, "transcribe",
                    "{\"language\":\"" + escaparJson(idioma) + "\"}", null, 0);
            String audio = "{\"rate\":16000,\"width\":2,\"channels\":1}";
            escreverEvento(out, "audio-start", audio, null, 0);
            for (int off = 0; off < pcm16k.length; off += 4096) {
                int n = Math.min(4096, pcm16k.length - off);
                byte[] pedaco = new byte[n];
                System.arraycopy(pcm16k, off, pedaco, 0, n);
                escreverEvento(out, "audio-chunk", audio, pedaco, n);
            }
            escreverEvento(out, "audio-stop", null, null, 0);
            out.flush();
            Evento e;
            while ((e = lerEvento(in)) != null) {
                if ("transcript".equals(e.tipo))
                    return campoTexto(e.dataJson, "text");
            }
            return null;
        } catch (Exception e) { return null; }
    }

    public static final class Audio {
        public byte[] pcm; public int taxa;
    }

    /** TTS: texto -> PCM16 (taxa vem no audio-start; Piper pt = 22050). */
    public Audio sintetizar(String texto) {
        try (Socket s = conectar()) {
            OutputStream out = s.getOutputStream();
            InputStream in = new BufferedInputStream(s.getInputStream());
            escreverEvento(out, "synthesize",
                    "{\"text\":\"" + escaparJson(texto) + "\"}", null, 0);
            out.flush();
            Audio a = new Audio(); a.taxa = 22050;
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            Evento e;
            while ((e = lerEvento(in)) != null) {
                if ("audio-start".equals(e.tipo) && e.dataJson != null) {
                    int r = campoInt(e.dataJson, "rate");
                    if (r > 0) a.taxa = r;
                } else if ("audio-chunk".equals(e.tipo) && e.payload != null) {
                    pcm.write(e.payload);
                } else if ("audio-stop".equals(e.tipo)) break;
            }
            if (pcm.size() == 0) return null;
            a.pcm = pcm.toByteArray();
            return a;
        } catch (Exception e) { return null; }
    }
}
