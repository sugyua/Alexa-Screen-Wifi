package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Item 9 - Backup/exportar config SEM segredos + restaurar.
 *
 * Regra dura: chave, token, local_key, senha, PIN e afins NUNCA entram no
 * backup - nem no nivel de cima das prefs, nem dentro de JSON guardado
 * como string (ex.: tuya_arquivo, avisos). A exclusao e explicita
 * ({@link #CHAVES_PROIBIDAS}) + por padrao no nome ({@link #ehSegredo}).
 * Restaurar tambem recusa segredo: um backup adulterado nao injeta chave.
 * Depois de restaurar, os segredos precisam ser repostos pelos fluxos
 * normais (QR LG/Tuya, chave Gemini) - isso e de proposito.
 *
 * Formato: {"formato":"ultron-backup-config","versao":1,"quando":...,
 *           "prefs":{"chave":{"t":"s|i|l|b|f|ss","v":valor}}}
 * Arquivo padrao: filesDir/backup-config.json (exportar/restaurar 1 toque
 * quando a UI chamar; nenhuma tela foi criada neste lote).
 */
final class BackupConfig {
    private BackupConfig() {}

    static final String ARQUIVO = "backup-config.json";

    /** Nomes exatos que nunca saem nem entram. */
    static final Set<String> CHAVES_PROIBIDAS = new HashSet<>(Arrays.asList(
            "gemini_chave", "lg_token", "lg_client_id", "pc_token",
            "ntfy_token", "ntfy_topico", "local_key", "api_key", "apikey",
            "senha", "password", "pin", "secret", "token", "chave"));

    /** Trechos que marcam segredo em qualquer nome de chave. */
    private static final String[] PADROES_SEGREDO = {
            "key", "token", "secret", "senha", "password", "passwd",
            "chave", "local_key", "api_key", "apikey", "pin", "credential",
            "auth", "bindkey", "cookie", "session"};

    static boolean ehSegredo(String chave) {
        if (chave == null) return true;
        String k = chave.toLowerCase(java.util.Locale.US);
        if (CHAVES_PROIBIDAS.contains(k)) return true;
        // tuya_<comodo>_key e o caso real; o padrao "key" ja cobre.
        for (String p : PADROES_SEGREDO) if (k.contains(p)) return true;
        return false;
    }

    // ------------------------------------------------------------------
    // Puros (espelho em testes-secos/teste_backup_config.py)
    // ------------------------------------------------------------------

    /** Copia do mapa sem nenhuma chave secreta; JSON-string e limpo por dentro. */
    static Map<String, Object> filtrar(Map<String, ?> origem) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (origem == null) return out;
        for (Map.Entry<String, ?> e : origem.entrySet()) {
            if (ehSegredo(e.getKey())) continue;
            Object v = e.getValue();
            if (v instanceof String) v = limparJsonSeFor((String) v);
            out.put(e.getKey(), v);
        }
        return out;
    }

    /** Se a string for JSON (objeto/array), remove chaves secretas recursivo. */
    static String limparJsonSeFor(String s) {
        if (s == null) return null;
        String t = s.trim();
        try {
            if (t.startsWith("{")) return limparObjeto(new JSONObject(t)).toString();
            if (t.startsWith("[")) return limparArray(new JSONArray(t)).toString();
        } catch (Exception ignored) {
            // Nao era JSON de verdade: devolve como esta.
        }
        return s;
    }

    private static JSONObject limparObjeto(JSONObject o) throws Exception {
        JSONObject out = new JSONObject();
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (ehSegredo(k)) continue;
            Object v = o.get(k);
            if (v instanceof JSONObject) v = limparObjeto((JSONObject) v);
            else if (v instanceof JSONArray) v = limparArray((JSONArray) v);
            out.put(k, v);
        }
        return out;
    }

    private static JSONArray limparArray(JSONArray a) throws Exception {
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            Object v = a.get(i);
            if (v instanceof JSONObject) v = limparObjeto((JSONObject) v);
            else if (v instanceof JSONArray) v = limparArray((JSONArray) v);
            out.put(v);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Exportar / restaurar (prefs "ultron")
    // ------------------------------------------------------------------
    static JSONObject exportar(Context ctx) throws Exception {
        SharedPreferences p = ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE);
        Map<String, Object> limpo = filtrar(p.getAll());
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, Object> e : limpo.entrySet()) {
            Object v = e.getValue();
            JSONObject item = new JSONObject();
            if (v instanceof String) { item.put("t", "s"); item.put("v", v); }
            else if (v instanceof Integer) { item.put("t", "i"); item.put("v", v); }
            else if (v instanceof Long) { item.put("t", "l"); item.put("v", v); }
            else if (v instanceof Boolean) { item.put("t", "b"); item.put("v", v); }
            else if (v instanceof Float) { item.put("t", "f"); item.put("v", ((Float) v).doubleValue()); }
            else if (v instanceof Set) {
                item.put("t", "ss");
                JSONArray arr = new JSONArray();
                for (Object o : (Set<?>) v) arr.put(String.valueOf(o));
                item.put("v", arr);
            } else continue;
            prefs.put(e.getKey(), item);
        }
        JSONObject raiz = new JSONObject();
        raiz.put("formato", "ultron-backup-config");
        raiz.put("versao", 1);
        raiz.put("quando", System.currentTimeMillis());
        raiz.put("prefs", prefs);
        return raiz;
    }

    /** Grava filesDir/backup-config.json. Retorna o arquivo. */
    static File exportarParaArquivo(Context ctx) throws Exception {
        File f = new File(ctx.getFilesDir(), ARQUIVO);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(exportar(ctx).toString(2).getBytes(StandardCharsets.UTF_8));
        }
        Watchdog.registrar(ctx, "backup config exportado (" + f.length() + " bytes, sem segredos)");
        return f;
    }

    /**
     * Restaura do JSON. Segredo no arquivo e ignorado (contado a parte).
     * Nao apaga prefs que nao estao no backup (restaurar != wipe).
     * Retorna [restauradas, ignoradasPorSegredo].
     */
    static int[] restaurar(Context ctx, JSONObject raiz) throws Exception {
        if (!"ultron-backup-config".equals(raiz.optString("formato"))) {
            throw new IllegalArgumentException("formato de backup desconhecido");
        }
        JSONObject prefs = raiz.getJSONObject("prefs");
        SharedPreferences.Editor ed = ctx
                .getSharedPreferences("ultron", Context.MODE_PRIVATE).edit();
        int ok = 0, ignoradas = 0;
        Iterator<String> it = prefs.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (ehSegredo(k)) { ignoradas++; continue; }
            JSONObject item = prefs.getJSONObject(k);
            String t = item.optString("t");
            switch (t) {
                case "s": ed.putString(k, limparJsonSeFor(item.optString("v"))); ok++; break;
                case "i": ed.putInt(k, item.optInt("v")); ok++; break;
                case "l": ed.putLong(k, item.optLong("v")); ok++; break;
                case "b": ed.putBoolean(k, item.optBoolean("v")); ok++; break;
                case "f": ed.putFloat(k, (float) item.optDouble("v")); ok++; break;
                case "ss": {
                    JSONArray arr = item.optJSONArray("v");
                    Set<String> set = new HashSet<>();
                    if (arr != null) for (int i = 0; i < arr.length(); i++) set.add(arr.optString(i));
                    ed.putStringSet(k, set); ok++; break;
                }
                default: ignoradas++; break;
            }
        }
        ed.apply();
        Watchdog.registrar(ctx, "backup config restaurado: " + ok
                + " prefs, " + ignoradas + " ignoradas (segredo/tipo)");
        Log.i("UltronBackup", "restauradas=" + ok + " ignoradas=" + ignoradas);
        return new int[]{ok, ignoradas};
    }

    static int[] restaurarDoArquivo(Context ctx) throws Exception {
        File f = new File(ctx.getFilesDir(), ARQUIVO);
        byte[] bytes = new byte[(int) f.length()];
        try (FileInputStream in = new FileInputStream(f)) {
            int lidos = 0;
            while (lidos < bytes.length) {
                int n = in.read(bytes, lidos, bytes.length - lidos);
                if (n < 0) break;
                lidos += n;
            }
        }
        return restaurar(ctx, new JSONObject(new String(bytes, StandardCharsets.UTF_8)));
    }
}
