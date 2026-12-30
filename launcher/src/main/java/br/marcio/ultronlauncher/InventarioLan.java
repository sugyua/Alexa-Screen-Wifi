package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Item 38: descoberta LAN unificada — Tuya (broadcast UDP 6666/6667),
 * LG (ThinQ Connect, nuvem), PC (servidor local/WoL), SSDP generico
 * (TV/impressora/roteador que responde M-SEARCH) e BLE (fonte
 * plugavel) num inventario so, com "aparelho novo" detectado por
 * comparacao com o inventario salvo.
 *
 * Segredos: nunca guarda local_key/token; id aparece mascarado no
 * texto (4 primeiros + 4 ultimos). O que persiste em prefs e so
 * fonte/id/nome/ip/detalhe/quando-visto.
 *
 * BLE honesto: coletar BLE de verdade exige permissao de scan +
 * localizacao no Android 11 e nao foi testado com a Echo offline;
 * por isso a fonte BLE e uma interface plugavel (FonteBle) e, sem
 * ela, o inventario declara "BLE: nao coletado" em vez de fingir
 * lista vazia. Modelo/persistencia/diff ja aceitam BLE.
 */
public final class InventarioLan {

    private InventarioLan() { }

    public enum Fonte { TUYA, LG, PC, SSDP, BLE }

    public static final class Aparelho {
        public final Fonte fonte;
        public final String id;      // id estavel da fonte (sem segredo)
        public String nome;
        public String ip;            // "" se desconhecido/nuvem
        public String detalhe;       // ex.: "configurada", "ON", tipo
        public boolean conhecido;    // ja configurado no Ultron
        public long vistoEmMs;

        Aparelho(Fonte fonte, String id, String nome, String ip,
                 String detalhe, boolean conhecido, long vistoEmMs) {
            this.fonte = fonte;
            this.id = id == null ? "" : id;
            this.nome = nome == null ? "" : nome;
            this.ip = ip == null ? "" : ip;
            this.detalhe = detalhe == null ? "" : detalhe;
            this.conhecido = conhecido;
            this.vistoEmMs = vistoEmMs;
        }

        String chave() {
            return fonte + ":" + (!id.isEmpty() ? id : ip);
        }

        public String idMascarado() {
            if (id.length() <= 10) return id;
            return id.substring(0, 4) + "…" + id.substring(id.length() - 4);
        }

        public String linha(long agoraMs) {
            StringBuilder sb = new StringBuilder();
            sb.append(fonte).append(" ")
                    .append(nome.isEmpty() ? idMascarado() : nome);
            if (!ip.isEmpty()) sb.append(" @ ").append(ip);
            if (!detalhe.isEmpty()) sb.append(" — ").append(detalhe);
            sb.append(conhecido ? " ✓" : " (novo/sem config)");
            sb.append(" · ").append(FilaCasa.textoIdadeMs(agoraMs - vistoEmMs));
            return sb.toString();
        }
    }

    /** Fonte BLE plugavel: devolve aparelhos vistos num scan curto. */
    public interface FonteBle {
        List<Aparelho> escanear(long duracaoMs) throws Exception;
    }

    public static final class Inventario {
        public final List<Aparelho> aparelhos = new ArrayList<>();
        public final List<String> notas = new ArrayList<>(); // ex.: BLE nao coletado
        public long coletadoEmMs;

        void adicionar(Aparelho a) {
            for (Aparelho x : aparelhos) {
                if (x.chave().equals(a.chave())) {
                    // mesmo aparelho: fica o dado mais recente/completo
                    if (!a.nome.isEmpty()) x.nome = a.nome;
                    if (!a.ip.isEmpty()) x.ip = a.ip;
                    if (!a.detalhe.isEmpty()) x.detalhe = a.detalhe;
                    x.conhecido = x.conhecido || a.conhecido;
                    x.vistoEmMs = Math.max(x.vistoEmMs, a.vistoEmMs);
                    return;
                }
            }
            aparelhos.add(a);
        }

        /** Aparelhos que nao estavam no inventario anterior. */
        public List<Aparelho> novosComparadoA(Inventario anterior) {
            List<Aparelho> novos = new ArrayList<>();
            if (anterior == null) return novos;
            for (Aparelho a : aparelhos) {
                boolean existia = false;
                for (Aparelho b : anterior.aparelhos) {
                    if (a.chave().equals(b.chave())) { existia = true; break; }
                }
                if (!existia) novos.add(a);
            }
            return novos;
        }

        public String texto() {
            long agora = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            sb.append("Inventario LAN (").append(aparelhos.size())
                    .append(" aparelho(s), coletado ")
                    .append(FilaCasa.textoIdadeMs(agora - coletadoEmMs))
                    .append("):");
            for (Aparelho a : aparelhos) sb.append("\n• ").append(a.linha(agora));
            for (String n : notas) sb.append("\n• ").append(n);
            return sb.toString();
        }

        // Persistencia simples e legivel: uma linha por aparelho,
        // campos separados por | com escape de | e quebra de linha.
        String serializar() {
            StringBuilder sb = new StringBuilder();
            for (Aparelho a : aparelhos) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(a.fonte).append("|").append(esc(a.id)).append("|")
                        .append(esc(a.nome)).append("|").append(esc(a.ip))
                        .append("|").append(esc(a.detalhe)).append("|")
                        .append(a.conhecido ? "1" : "0").append("|")
                        .append(a.vistoEmMs);
            }
            return sb.toString();
        }

        static Inventario desserializar(String s) {
            Inventario inv = new Inventario();
            if (s == null || s.isEmpty()) return inv;
            for (String linha : s.split("\n")) {
                String[] p = linha.split("\\|", -1);
                if (p.length < 7) continue;
                try {
                    inv.adicionar(new Aparelho(Fonte.valueOf(p[0]), des(p[1]),
                            des(p[2]), des(p[3]), des(p[4]),
                            "1".equals(p[5]), Long.parseLong(p[6])));
                } catch (Exception ignored) { }
            }
            return inv;
        }

        private static String esc(String s) {
            return s.replace("\\", "\\\\").replace("|", "\\p")
                    .replace("\n", " ");
        }

        private static String des(String s) {
            return s.replace("\\p", "|").replace("\\\\", "\\");
        }
    }

    // ---------- coleta (rodar fora da thread de UI; ~8s no pior caso) ----------

    public static Inventario coletar(Context c) {
        return coletar(c, null);
    }

    public static Inventario coletar(Context c, FonteBle fonteBle) {
        Inventario inv = new Inventario();
        inv.coletadoEmMs = System.currentTimeMillis();
        coletarTuya(c, inv);
        coletarLg(c, inv);
        coletarPc(c, inv);
        coletarSsdp(inv);
        if (fonteBle == null) {
            inv.notas.add("BLE: nao coletado (sem fonte de scan neste lote)");
        } else {
            try {
                List<Aparelho> ble = fonteBle.escanear(4000);
                if (ble != null) for (Aparelho a : ble) inv.adicionar(a);
            } catch (Exception e) {
                inv.notas.add("BLE: falhou (" + e.getMessage() + ")");
            }
        }
        return inv;
    }

    private static void coletarTuya(Context c, Inventario inv) {
        SharedPreferences p = c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
        // id configurado -> comodo (p/ marcar conhecido e nomear)
        Map<String, String> configuradas = new LinkedHashMap<>();
        for (String comodo : LampadasTuya.COMODOS) {
            String id = p.getString("tuya_" + comodo + "_id", "");
            if (!id.isEmpty()) configuradas.put(id, comodo);
        }
        Map<String, String> achados = LampadasTuya.descobrir();
        long agora = System.currentTimeMillis();
        for (Map.Entry<String, String> e : achados.entrySet()) {
            String comodo = configuradas.get(e.getKey());
            inv.adicionar(new Aparelho(Fonte.TUYA, e.getKey(),
                    comodo == null ? "lampada Tuya" : "luz do " + comodo,
                    e.getValue(),
                    comodo == null ? "sem chave no Ultron" : "configurada",
                    comodo != null, agora));
            if (comodo != null) {
                // IP fresco da descoberta vale ouro: atualiza a pref
                p.edit().putString("tuya_" + comodo + "_ip", e.getValue()).apply();
            }
        }
        // configurada mas nao vista no broadcast: entra como ausente
        for (Map.Entry<String, String> e : configuradas.entrySet()) {
            if (!achados.containsKey(e.getKey())) {
                inv.adicionar(new Aparelho(Fonte.TUYA, e.getKey(),
                        "luz do " + e.getValue(),
                        p.getString("tuya_" + e.getValue() + "_ip", ""),
                        "configurada, nao vista agora (desligada/fora da rede?)",
                        true, agora));
            }
        }
        if (achados.isEmpty())
            inv.notas.add("Tuya: nenhum broadcast ouvido na janela de descoberta");
    }

    private static void coletarLg(Context c, Inventario inv) {
        if (!ArLg.temToken(c)) {
            inv.notas.add("LG: sem token ThinQ (tela CASA)");
            return;
        }
        long agora = System.currentTimeMillis();
        for (String[] d : ArLg.listarAparelhos(c)) {
            // d = {deviceId, nome, tipo}
            inv.adicionar(new Aparelho(Fonte.LG, d[0], d[1], "",
                    d[2] + " (nuvem ThinQ)", true, agora));
        }
    }

    private static void coletarPc(Context c, Inventario inv) {
        String url = PcControl.pcUrl(c);
        String host = "";
        try { host = new java.net.URL(url).getHost(); } catch (Exception ignored) { }
        boolean ligado = PcControl.pcLigado(c);
        inv.adicionar(new Aparelho(Fonte.PC, "pc-marcio", "PC",
                host == null ? "" : host,
                ligado ? "ligado (servidor respondeu)" : "desligado/sem resposta",
                !url.isEmpty(), System.currentTimeMillis()));
    }

    /** SSDP M-SEARCH (2s): quem responder entra como descoberto. */
    private static void coletarSsdp(Inventario inv) {
        String busca = "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: 239.255.255.250:1900\r\n"
                + "MAN: \"ssdp:discover\"\r\n"
                + "MX: 1\r\n"
                + "ST: ssdp:all\r\n\r\n";
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(500);
            byte[] dados = busca.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            s.send(new DatagramPacket(dados, dados.length,
                    InetAddress.getByName("239.255.255.250"), 1900));
            long fim = System.currentTimeMillis() + 2000;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < fim) {
                DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                try { s.receive(pkt); } catch (Exception e) { continue; }
                String txt = new String(pkt.getData(), 0, pkt.getLength(),
                        java.nio.charset.StandardCharsets.UTF_8);
                Aparelho a = aparelhoDeSsdp(txt,
                        pkt.getAddress().getHostAddress(),
                        System.currentTimeMillis());
                if (a != null) inv.adicionar(a);
            }
        } catch (Exception e) {
            inv.notas.add("SSDP: falhou (" + e.getMessage() + ")");
        }
    }

    /** Parse puro de resposta SSDP (testavel seco). */
    static Aparelho aparelhoDeSsdp(String resposta, String ip, long agoraMs) {
        if (resposta == null) return null;
        String usn = "", st = "", server = "";
        for (String linha : resposta.split("\r?\n")) {
            int i = linha.indexOf(':');
            if (i <= 0) continue;
            String k = linha.substring(0, i).trim().toUpperCase();
            String v = linha.substring(i + 1).trim();
            if (k.equals("USN")) usn = v;
            else if (k.equals("ST")) st = v;
            else if (k.equals("SERVER")) server = v;
        }
        if (usn.isEmpty() && st.isEmpty()) return null;
        String detalhe = st + (server.isEmpty() ? "" : " · " + server);
        return new Aparelho(Fonte.SSDP, usn.isEmpty() ? ip + "/" + st : usn,
                "", ip, detalhe, false, agoraMs);
    }

    // ---------- persistencia + novidade ----------

    private static final String PREF = "inventario_lan_v1";

    public static Inventario salvo(Context c) {
        return Inventario.desserializar(
                c.getSharedPreferences("ultron", Context.MODE_PRIVATE)
                        .getString(PREF, ""));
    }

    /** Coleta, compara com o salvo, salva o novo e devolve texto + novos. */
    public static String coletarESalvar(Context c) {
        Inventario anterior = salvo(c);
        Inventario atual = coletar(c);
        List<Aparelho> novos = atual.novosComparadoA(anterior);
        c.getSharedPreferences("ultron", Context.MODE_PRIVATE).edit()
                .putString(PREF, atual.serializar()).apply();
        StringBuilder sb = new StringBuilder(atual.texto());
        if (!novos.isEmpty()) {
            sb.append("\nNOVO(S) desde a ultima coleta:");
            long agora = System.currentTimeMillis();
            for (Aparelho a : novos) sb.append("\n★ ").append(a.linha(agora));
        }
        return sb.toString();
    }
}
