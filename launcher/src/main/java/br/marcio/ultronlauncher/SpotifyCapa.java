package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.Rating;
import android.net.Uri;

/**
 * Item 44 - Spotify: capa desfocada de fundo + fila/curtidas 1 toque.
 * Desfoque sem biblioteca: reduz p/ 24x24, box-blur nos pixels (puro,
 * testavel) e amplia - fundo bonito e barato na athena. Escurece p/ o
 * texto seguir legivel. Curtir tenta a sessao de midia (Rating); se o
 * Spotify nao aceitar, abre as curtidas - nunca finge que curtiu.
 * Controles seguem SO na tela de musica; na inicial nada muda.
 */
final class SpotifyCapa {
    private SpotifyCapa() {}

    /** Box-blur puro sobre ARGB; raio em pixels, bordas presas (clamp). */
    static int[] boxBlur(int[] px, int w, int h, int raio) {
        if (px == null || w <= 0 || h <= 0 || raio < 1) return px;
        int[] tmp = new int[px.length];
        int[] out = new int[px.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long a = 0, r = 0, g = 0, b = 0; int n = 0;
                for (int dx = -raio; dx <= raio; dx++) {
                    int xx = Math.max(0, Math.min(w - 1, x + dx));
                    int p = px[y * w + xx];
                    a += (p >>> 24) & 0xFF; r += (p >> 16) & 0xFF;
                    g += (p >> 8) & 0xFF; b += p & 0xFF; n++;
                }
                tmp[y * w + x] = (int) ((a / n) << 24 | (r / n) << 16
                        | (g / n) << 8 | (b / n));
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long a = 0, r = 0, g = 0, b = 0; int n = 0;
                for (int dy = -raio; dy <= raio; dy++) {
                    int yy = Math.max(0, Math.min(h - 1, y + dy));
                    int p = tmp[yy * w + x];
                    a += (p >>> 24) & 0xFF; r += (p >> 16) & 0xFF;
                    g += (p >> 8) & 0xFF; b += p & 0xFF; n++;
                }
                out[y * w + x] = (int) ((a / n) << 24 | (r / n) << 16
                        | (g / n) << 8 | (b / n));
            }
        }
        return out;
    }

    /** Escurece multiplicando RGB por fator 0..1 (puro). */
    static int[] escurecer(int[] px, double fator) {
        if (px == null) return null;
        double f = Math.max(0, Math.min(1, fator));
        int[] out = new int[px.length];
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            out[i] = (p & 0xFF000000)
                    | ((int) (((p >> 16) & 0xFF) * f) << 16)
                    | ((int) (((p >> 8) & 0xFF) * f) << 8)
                    | (int) ((p & 0xFF) * f);
        }
        return out;
    }

    /** Capa -> fundo desfocado escuro (bitmap pequeno, ImageView amplia). */
    static Bitmap fundoDesfocado(Bitmap capa) {
        if (capa == null) return null;
        try {
            Bitmap mini = Bitmap.createScaledBitmap(capa, 24, 24, true);
            int[] px = new int[24 * 24];
            mini.getPixels(px, 0, 24, 0, 0, 24, 24);
            px = escurecer(boxBlur(boxBlur(px, 24, 24, 3), 24, 24, 3), 0.45);
            Bitmap out = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
            out.setPixels(px, 0, 24, 0, 0, 24, 24);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean abrirCurtidas(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("spotify:collection:tracks"));
            i.setPackage("com.spotify.music");
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return abrirSpotify(c);
        }
    }

    /** Fila nao tem deep link publico: abre o Spotify (fila fica la). */
    static boolean abrirFila(Context c) { return abrirSpotify(c); }

    static boolean abrirSpotify(Context c) {
        Intent i = c.getPackageManager()
                .getLaunchIntentForPackage("com.spotify.music");
        if (i == null) return false;
        c.startActivity(i);
        return true;
    }

    /** Curtir via sessao de midia; false = nao deu (quem chama avisa). */
    static boolean curtirAtual() {
        try {
            if (MidiaListener.controle == null) return false;
            MidiaListener.controle.getTransportControls()
                    .setRating(Rating.newHeartRating(true));
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
