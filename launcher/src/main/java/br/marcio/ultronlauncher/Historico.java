package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Item 22 - Historico/gráficos mini: temp do quarto, lux, uso ar/luz.
 * Amostra a cada 5 min, teto de 7 dias (2016 amostras), guardado compacto
 * nas prefs (CSV). NaN = sem leitura (nunca inventa). Mini-grafico e uma
 * View simples (linha), sem biblioteca. Logica pura: codificar/decodificar,
 * podar, estatisticas, pontos do grafico (espelho nos testes secos).
 */
final class Historico {
    private Historico() {}
    static final long INTERVALO_MS = 5L * 60 * 1000;
    static final int MAX_AMOSTRAS = 2016; // 7 dias a cada 5 min

    static final class Amostra {
        long quandoMs;
        double tempC = Double.NaN, lux = Double.NaN;
        int ar = -1, luz = -1; // -1 desconhecido, 0 off, 1 on
        Amostra() {}
        Amostra(long q, double t, double l, int a, int z) {
            quandoMs = q; tempC = t; lux = l; ar = a; luz = z;
        }
    }

    static String codificar(List<Amostra> lista) {
        StringBuilder sb = new StringBuilder();
        for (Amostra a : lista) {
            if (sb.length() > 0) sb.append(';');
            sb.append(a.quandoMs / 60000L).append(',')
              .append(Double.isNaN(a.tempC) ? "" :
                      String.format(Locale.US, "%.1f", a.tempC)).append(',')
              .append(Double.isNaN(a.lux) ? "" :
                      String.format(Locale.US, "%.0f", a.lux)).append(',')
              .append(a.ar).append(',').append(a.luz);
        }
        return sb.toString();
    }

    static List<Amostra> decodificar(String s) {
        List<Amostra> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String parte : s.split(";")) {
            try {
                String[] f = parte.split(",", -1);
                Amostra a = new Amostra();
                a.quandoMs = Long.parseLong(f[0]) * 60000L;
                a.tempC = f[1].isEmpty() ? Double.NaN : Double.parseDouble(f[1]);
                a.lux = f[2].isEmpty() ? Double.NaN : Double.parseDouble(f[2]);
                a.ar = Integer.parseInt(f[3]);
                a.luz = Integer.parseInt(f[4]);
                out.add(a);
            } catch (Exception ignored) { /* linha podre nao derruba o resto */ }
        }
        return out;
    }

    /** Acrescenta respeitando intervalo e teto; devolve true se gravou. */
    static boolean acrescentar(List<Amostra> lista, Amostra nova) {
        if (!lista.isEmpty()) {
            Amostra ult = lista.get(lista.size() - 1);
            if (nova.quandoMs - ult.quandoMs < INTERVALO_MS) return false;
        }
        lista.add(nova);
        while (lista.size() > MAX_AMOSTRAS) lista.remove(0);
        return true;
    }

    static final class Stats {
        int n = 0; double min = Double.NaN, max = Double.NaN, media = Double.NaN;
        double pctLigado = Double.NaN; // p/ ar/luz
    }

    /** campo: "temp" | "lux" | "ar" | "luz"; janelaMs<=0 = tudo. */
    static Stats stats(List<Amostra> lista, String campo, long agoraMs,
                       long janelaMs) {
        Stats s = new Stats();
        double soma = 0; int ligados = 0, conhecidos = 0;
        for (Amostra a : lista) {
            if (janelaMs > 0 && agoraMs - a.quandoMs > janelaMs) continue;
            double v;
            if ("temp".equals(campo)) v = a.tempC;
            else if ("lux".equals(campo)) v = a.lux;
            else if ("ar".equals(campo)) v = a.ar;
            else v = a.luz;
            if (Double.isNaN(v) || v < 0 && ("ar".equals(campo)
                    || "luz".equals(campo))) continue;
            s.n++; soma += v;
            if (Double.isNaN(s.min) || v < s.min) s.min = v;
            if (Double.isNaN(s.max) || v > s.max) s.max = v;
            if ("ar".equals(campo) || "luz".equals(campo)) {
                conhecidos++; if (v > 0) ligados++;
            }
        }
        if (s.n > 0) s.media = soma / s.n;
        if (conhecidos > 0) s.pctLigado = 100.0 * ligados / conhecidos;
        return s;
    }

    /** Pontos normalizados 0..1 p/ o mini-grafico (NaN vira -1 = buraco). */
    static double[] pontos(List<Amostra> lista, String campo, int maxPontos) {
        List<Double> vals = new ArrayList<>();
        for (Amostra a : lista) {
            vals.add("temp".equals(campo) ? a.tempC : a.lux);
        }
        // reduz por media de balde, preservando buracos
        while (vals.size() > maxPontos && vals.size() > 1) {
            List<Double> novo = new ArrayList<>();
            for (int i = 0; i < vals.size(); i += 2) {
                double x = vals.get(i);
                double y = i + 1 < vals.size() ? vals.get(i + 1) : Double.NaN;
                if (Double.isNaN(x)) novo.add(y);
                else if (Double.isNaN(y)) novo.add(x);
                else novo.add((x + y) / 2.0);
            }
            vals = novo;
        }
        double min = Double.NaN, max = Double.NaN;
        for (double v : vals) if (!Double.isNaN(v)) {
            if (Double.isNaN(min) || v < min) min = v;
            if (Double.isNaN(max) || v > max) max = v;
        }
        double[] out = new double[vals.size()];
        for (int i = 0; i < vals.size(); i++) {
            double v = vals.get(i);
            if (Double.isNaN(v) || Double.isNaN(min)) out[i] = -1;
            else if (max - min < 0.001) out[i] = 0.5;
            else out[i] = (v - min) / (max - min);
        }
        return out;
    }

    static String resumo(List<Amostra> lista, long agoraMs) {
        if (lista.isEmpty()) return "Histórico vazio ainda (amostra a cada 5 min).";
        Stats t = stats(lista, "temp", agoraMs, 24L * 3600 * 1000);
        Stats ar = stats(lista, "ar", agoraMs, 24L * 3600 * 1000);
        Stats luz = stats(lista, "luz", agoraMs, 24L * 3600 * 1000);
        StringBuilder sb = new StringBuilder("Últimas 24h: ");
        sb.append(t.n == 0 ? "temp sem leitura"
                : String.format(Locale.US, "quarto %.0f–%.0f°C (média %.1f)",
                        t.min, t.max, t.media));
        if (!Double.isNaN(ar.pctLigado))
            sb.append(String.format(Locale.US, " · ar ligado %.0f%% do tempo",
                    ar.pctLigado));
        if (!Double.isNaN(luz.pctLigado))
            sb.append(String.format(Locale.US, " · luz quarto %.0f%%",
                    luz.pctLigado));
        sb.append(" · ").append(lista.size()).append(" amostras (7 dias máx)");
        return sb.toString();
    }

    // ---------- cola Android ----------
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }
    static boolean ligado(Context c) {
        return prefs(c).getBoolean("historico_ligado", true);
    }
    static List<Amostra> ler(Context c) {
        return decodificar(prefs(c).getString("historico_csv", ""));
    }
    /** Registra se venceu o intervalo; temp NaN quando ar sem token. */
    static synchronized void registrar(Context c, double tempC,
                                       Boolean arLigado, Boolean luzLigada) {
        if (!ligado(c)) return;
        long agora = System.currentTimeMillis();
        if (agora - prefs(c).getLong("historico_ultimo_ms", 0) < INTERVALO_MS)
            return;
        List<Amostra> lista = ler(c);
        Amostra a = new Amostra(System.currentTimeMillis(), tempC,
                Brilho.luxAtual < 0 ? Double.NaN : Brilho.luxAtual,
                arLigado == null ? -1 : arLigado ? 1 : 0,
                luzLigada == null ? -1 : luzLigada ? 1 : 0);
        if (acrescentar(lista, a)) {
            prefs(c).edit().putString("historico_csv", codificar(lista))
                    .putLong("historico_ultimo_ms", agora).apply();
        }
    }

    /** Mini-grafico de linha (temp ou lux), buraco = quebra a linha. */
    static final class MiniGrafico extends View {
        private double[] pts = new double[0];
        private final Paint tinta = new Paint(Paint.ANTI_ALIAS_FLAG);
        MiniGrafico(Context c) { super(c); }
        void definir(double[] p) { pts = p == null ? new double[0] : p; invalidate(); }
        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            int w = getWidth(), h = getHeight();
            tinta.setColor(Color.parseColor("#33333D"));
            tinta.setStrokeWidth(2f);
            cv.drawLine(0, h - 4, w, h - 4, tinta);
            if (pts.length < 2) return;
            tinta.setColor(MainActivity.VERMELHO);
            tinta.setStrokeWidth(4f);
            float px = -1, py = -1;
            for (int i = 0; i < pts.length; i++) {
                if (pts[i] < 0) { px = -1; continue; }
                float x = (float) i * w / (pts.length - 1);
                float y = (float) ((1.0 - pts[i]) * (h - 16) + 8);
                if (px >= 0) cv.drawLine(px, py, x, y, tinta);
                px = x; py = y;
            }
        }
    }
}
