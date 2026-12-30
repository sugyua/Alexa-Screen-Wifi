package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Item 32 - Push ntfy (presenca/ar/queda de luz-PC) sem Google e sem
 * conta paga. Cliente de PUBLICACAO: a Echo posta num topico; o celular
 * do Marcio assina o mesmo topico no app ntfy (UnifiedPush).
 *
 * Servidor: ver echo-android/ntfy-plano.md. Resumo honesto: ntfy.sh
 * publico funciona gratis, mas o topico e a unica "senha" (quem souber
 * o nome le/posta) - usar topico longo e aleatorio, nunca dado sensivel.
 * Self-host no PC so serve com PC ligado; p/ alerta fora de casa de
 * verdade, servidor sempre ligado (VPS barata/self-host) e decisao dele.
 *
 * Config nas prefs "ultron": ntfy_server (ex.: https://ntfy.sh),
 * ntfy_topico (tratado como segredo no backup), ntfy_token (opcional,
 * so p/ servidor proprio com auth; tambem fora do backup).
 * Sem servidor/topico configurados: nao publica nada, sem erro na tela.
 */
final class NtfyCliente {
    private NtfyCliente() {}

    static final int PRIORIDADE_MIN = 1;
    static final int PRIORIDADE_PADRAO = 3;
    static final int PRIORIDADE_ALTA = 4;
    static final int PRIORIDADE_URGENTE = 5;

    interface Resultado { void fim(boolean ok, int http); }

    /** Publica em thread propria; callback pode ser null. */
    static void publicar(Context ctx, String titulo, String mensagem,
                         int prioridade, String tags, Resultado cb) {
        SharedPreferences p = ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE);
        String server = p.getString("ntfy_server", "");
        String topico = p.getString("ntfy_topico", "");
        String token = p.getString("ntfy_token", "");
        if (!configurado(server, topico)) {
            Log.i("NtfyCliente", "nao configurado; nada publicado");
            if (cb != null) cb.fim(false, 0);
            return;
        }
        new Thread(() -> {
            int http = publicarSincrono(server, topico, token, titulo,
                    mensagem, prioridade, tags);
            if (cb != null) cb.fim(http >= 200 && http < 300, http);
        }, "ntfy").start();
    }

    /** Atalhos dos eventos do item 32 (texto curto, sem dado sensivel). */
    static void eventoPresenca(Context ctx, boolean emCasa) {
        publicar(ctx, "Ultron Echo", emCasa ? "Presenca detectada no quarto"
                : "Quarto sem presenca", PRIORIDADE_PADRAO, "house", null);
    }

    static void eventoAr(Context ctx, String detalhe) {
        publicar(ctx, "Ultron Echo", "Ar: " + detalhe,
                PRIORIDADE_PADRAO, "snowflake", null);
    }

    static void eventoQueda(Context ctx, String oQue) {
        publicar(ctx, "Ultron Echo", "Queda: " + oQue,
                PRIORIDADE_ALTA, "warning", null);
    }

    /** POST {server}/{topico} corpo=mensagem, headers Title/Priority/Tags. */
    static int publicarSincrono(String server, String topico, String token,
                                String titulo, String mensagem,
                                int prioridade, String tags) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(montarUrl(server, topico)).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setDoOutput(true);
            if (titulo != null && !titulo.isEmpty()) {
                c.setRequestProperty("Title", cabecalhoSeguro(titulo));
            }
            c.setRequestProperty("Priority",
                    String.valueOf(limitarPrioridade(prioridade)));
            if (tags != null && !tags.isEmpty()) {
                c.setRequestProperty("Tags", cabecalhoSeguro(tags));
            }
            if (token != null && !token.isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            byte[] corpo = (mensagem == null ? "" : mensagem)
                    .getBytes(StandardCharsets.UTF_8);
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            try (OutputStream out = c.getOutputStream()) { out.write(corpo); }
            int http = c.getResponseCode();
            Log.i("NtfyCliente", "publicado http=" + http);
            return http;
        } catch (Exception e) {
            Log.w("NtfyCliente", "falhou: " + e.getMessage());
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------------
    // Puros (espelho em testes-secos/teste_ntfy.py)
    // ------------------------------------------------------------------
    static boolean configurado(String server, String topico) {
        return server != null && !server.trim().isEmpty()
                && topicoValido(topico);
    }

    /** Topico ntfy: letras/numeros/-/_ , 1-64. Curto demais = adivinhavel. */
    static boolean topicoValido(String topico) {
        if (topico == null) return false;
        String t = topico.trim();
        if (t.length() < 8 || t.length() > 64) return false;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_';
            if (!ok) return false;
        }
        return true;
    }

    static String montarUrl(String server, String topico) {
        String s = server.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s + "/" + topico.trim();
    }

    static int limitarPrioridade(int p) {
        return Math.max(PRIORIDADE_MIN, Math.min(PRIORIDADE_URGENTE, p));
    }

    /** Header HTTP nao aceita quebra de linha nem acento cru confiavel. */
    static String cabecalhoSeguro(String s) {
        String limpo = s.replaceAll("[\\r\\n]+", " ").trim();
        // Remove nao-ASCII do header (corpo UTF-8 leva o texto completo).
        limpo = limpo.replaceAll("[^\\x20-\\x7E]", "");
        return limpo.length() > 120 ? limpo.substring(0, 120) : limpo;
    }

    static String topicoSugerido(String aleatorio) {
        // So formata; o aleatorio de verdade e gerado fora (nunca fixo aqui).
        return ("ultron-echo-" + aleatorio).toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9-_]", "");
    }
}
