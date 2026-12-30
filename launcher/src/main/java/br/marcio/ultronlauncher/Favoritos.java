package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Item 23 - Favoritos reordenaveis do painel modelo 3.
 * Ordem guardada em prefs (CSV de ids); id desconhecido/duplicado e
 * descartado, id que falta entra no fim na ordem padrao (painel cresce
 * sem quebrar quem ja tinha ordem salva). Reordenar: botoes subir/descer
 * no pop-up de detalhe (segurar favorito) - sem arrastar, que em tela
 * de 1280x800 com dedo cansado erra mais. Logica pura testavel a seco.
 */
final class Favoritos {
    private Favoritos() {}
    static final String[] PADRAO = {"quarto", "banheiro", "ar", "pc", "spotify"};

    static List<String> sanitizar(String csv) {
        List<String> out = new ArrayList<>();
        if (csv != null) {
            for (String id : csv.split(",")) {
                String limpo = id.trim();
                if (Arrays.asList(PADRAO).contains(limpo)
                        && !out.contains(limpo)) out.add(limpo);
            }
        }
        for (String id : PADRAO) if (!out.contains(id)) out.add(id);
        return out;
    }

    /** Move id delta posicoes (-1 sobe, +1 desce); borda = nao mexe. */
    static List<String> mover(List<String> ordem, String id, int delta) {
        List<String> out = new ArrayList<>(ordem);
        int i = out.indexOf(id);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= out.size()) return out;
        out.remove(i);
        out.add(j, id);
        return out;
    }

    static String codificar(List<String> ordem) {
        StringBuilder sb = new StringBuilder();
        for (String id : ordem) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        return sb.toString();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }
    static List<String> ordem(Context c) {
        return sanitizar(prefs(c).getString("favoritos_ordem", ""));
    }
    static List<String> moverESalvar(Context c, String id, int delta) {
        List<String> nova = mover(ordem(c), id, delta);
        prefs(c).edit().putString("favoritos_ordem", codificar(nova)).apply();
        return nova;
    }
}
