package br.marcio.ultronlauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

/**
 * Rosto animado do Ultron, desenhado em codigo (Canvas): placa metalica
 * angular original, olhos vermelhos brilhantes e boca em grade.
 * Estados: repouso (respira/pisca), ouvindo, pensando, falando, erro.
 * CPU leve: ~10 fps em repouso, ~30 fps nos outros estados.
 */
public class RostoView extends View {
    public static final String REPOUSO = "repouso";
    public static final String OUVINDO = "ouvindo";
    public static final String PENSANDO = "pensando";
    public static final String FALANDO = "falando";
    public static final String ERRO = "erro";

    public static final String MODELO_INTEIRO = "inteiro";
    public static final String MODELO_OLHOS = "olhos";

    private String estado = REPOUSO;
    private String modelo;
    private String legenda = "";
    private boolean rodando = false;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Runnable tique = new Runnable() {
        @Override public void run() {
            if (!rodando) return;
            invalidate();
            postDelayed(this, REPOUSO.equals(estado) ? 100 : 33);
        }
    };

    public RostoView(Context c) {
        super(c);
        setBackgroundColor(Color.BLACK);
        modelo = c.getSharedPreferences("ultron", Context.MODE_PRIVATE)
                .getString("rosto_modelo", MODELO_INTEIRO);
    }

    /** Modelo A (rosto inteiro) ou B (so olhos); escolha salva nas prefs. */
    public void setModelo(String novo) {
        modelo = MODELO_OLHOS.equals(novo) ? MODELO_OLHOS : MODELO_INTEIRO;
        getContext().getSharedPreferences("ultron", Context.MODE_PRIVATE)
                .edit().putString("rosto_modelo", modelo).apply();
        Log.i("UltronRosto", "modelo=" + modelo);
        invalidate();
    }

    public String getModelo() { return modelo; }

    public void setEstado(String novo) {
        if (novo == null) novo = REPOUSO;
        novo = novo.toLowerCase().trim();
        if (!novo.equals(REPOUSO) && !novo.equals(OUVINDO) && !novo.equals(PENSANDO)
                && !novo.equals(FALANDO) && !novo.equals(ERRO)) novo = REPOUSO;
        if (!novo.equals(estado)) {
            estado = novo;
            Log.i("UltronRosto", "estado=" + estado);
        }
        invalidate();
    }

    public String getEstado() { return estado; }
    public void setLegenda(String s) { legenda = s == null ? "" : s; invalidate(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        rodando = true;
        removeCallbacks(tique);
        post(tique);
    }

    @Override protected void onDetachedFromWindow() {
        rodando = false;
        removeCallbacks(tique);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float w = getWidth(), h = getHeight();
        if (w < 50 || h < 50) return;
        long agora = SystemClock.uptimeMillis();
        double t = agora / 1000.0;

        // geometria: cabeca centrada, escala pela menor dimensao
        float cx = w / 2f;
        // modelo A: escala reduzida p/ testa e queixo caberem na tela
        float escala = Math.min(w * 0.94f / 600f, h * 0.82f / 680f);
        float respiro = REPOUSO.equals(estado)
                ? (float) (1.0 + 0.012 * Math.sin(t * 1.4)) : 1f;
        float s = escala * respiro;
        float cy = h * 0.46f + (REPOUSO.equals(estado)
                ? (float) (4 * Math.sin(t * 1.4)) : 0);

        // brilho de fundo conforme estado
        float pulso = 0.5f + 0.5f * (float) Math.sin(t * (OUVINDO.equals(estado) ? 6 : 2));
        int brilhoFundo = ERRO.equals(estado) ? 18
                : (int) (26 + 30 * (OUVINDO.equals(estado) || FALANDO.equals(estado) ? pulso : 0.35f));
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(brilhoFundo, 2, 2));
        cv.drawCircle(cx, cy, 330 * s, p);
        p.setColor(Color.rgb(brilhoFundo / 2, 1, 1));
        cv.drawCircle(cx, cy, 430 * s, p);

        if (MODELO_OLHOS.equals(modelo)) {
            desenharSoOlhos(cv, w, h, agora, t, pulso);
            desenharLegenda(cv, w, h, escala);
            return;
        }

        // placa da cabeca: poligono angular (testa larga, queixo estreito)
        Path cabeca = new Path();
        float[][] pts = {
                {-230, -300}, {230, -300}, {285, -150}, {255, 90},
                {165, 300}, {70, 345}, {-70, 345}, {-165, 300},
                {-255, 90}, {-285, -150}};
        for (int i = 0; i < pts.length; i++) {
            float x = cx + pts[i][0] * s, y = cy + pts[i][1] * s;
            if (i == 0) cabeca.moveTo(x, y); else cabeca.lineTo(x, y);
        }
        cabeca.close();
        p.setColor(Color.rgb(38, 40, 46));
        cv.drawPath(cabeca, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5 * s);
        p.setColor(Color.rgb(120, 126, 138));
        cv.drawPath(cabeca, p);

        // placas internas: testa e bochechas (linhas metalicas)
        p.setStrokeWidth(3 * s);
        p.setColor(Color.rgb(86, 92, 104));
        linha(cv, cx, cy, s, -230, -205, 230, -205);
        linha(cv, cx, cy, s, -255, 40, -150, 190);
        linha(cv, cx, cy, s, 255, 40, 150, 190);
        linha(cv, cx, cy, s, 0, -300, 0, -205);
        // parafusos nos cantos da testa
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(150, 156, 168));
        for (float[] parafuso : new float[][]{{-205, -262}, {205, -262}, {-238, -120}, {238, -120}}) {
            cv.drawCircle(cx + parafuso[0] * s, cy + parafuso[1] * s, 9 * s, p);
        }

        // sobrancelha angular
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(16 * s);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(Color.rgb(18, 19, 23));
        float sobY = ERRO.equals(estado) ? -88 : -118;
        linha(cv, cx, cy, s, -205, sobY - 26, -45, sobY + 22);
        linha(cv, cx, cy, s, 205, sobY - 26, 45, sobY + 22);

        // olhos
        boolean piscando = REPOUSO.equals(estado) && (agora % 4200) < 140;
        float abertura = piscando ? 0.08f
                : OUVINDO.equals(estado) ? 1.25f
                : PENSANDO.equals(estado) ? 0.55f
                : ERRO.equals(estado) ? 0.35f : 1f;
        float olharX = PENSANDO.equals(estado) ? (float) (26 * Math.sin(t * 2.6)) : 0;
        int olhoCor = ERRO.equals(estado)
                ? Color.rgb(140, 60, 10)
                : Color.rgb(255, (int) (30 + 50 * pulso), 20);
        for (int lado = -1; lado <= 1; lado += 2) {
            float ex = cx + (lado * 118 + olharX) * s;
            float ey = cy - 55 * s;
            // halo
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(70, 225, 6, 0));
            cv.drawOval(new RectF(ex - 78 * s, ey - 34 * s * abertura,
                    ex + 78 * s, ey + 34 * s * abertura), p);
            // fenda do olho (losango angular)
            Path olho = new Path();
            olho.moveTo(ex - 62 * s, ey);
            olho.lineTo(ex - 18 * s, ey - 20 * s * abertura);
            olho.lineTo(ex + 52 * s, ey - 12 * s * abertura);
            olho.lineTo(ex + 62 * s, ey + 6 * s * abertura);
            olho.lineTo(ex + 10 * s, ey + 18 * s * abertura);
            olho.lineTo(ex - 48 * s, ey + 12 * s * abertura);
            olho.close();
            p.setColor(olhoCor);
            cv.drawPath(olho, p);
            if (ERRO.equals(estado)) { // X sobre o olho
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(7 * s);
                p.setColor(Color.rgb(255, 170, 0));
                cv.drawLine(ex - 30 * s, ey - 26 * s, ex + 30 * s, ey + 26 * s, p);
                cv.drawLine(ex + 30 * s, ey - 26 * s, ex - 30 * s, ey + 26 * s, p);
            }
        }

        // nariz: placa triangular simples
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4 * s);
        p.setColor(Color.rgb(96, 102, 114));
        linha(cv, cx, cy, s, 0, 10, -26, 105);
        linha(cv, cx, cy, s, 0, 10, 26, 105);
        linha(cv, cx, cy, s, -26, 105, 26, 105);

        // boca em grade: abertura conforme estado/fala
        float bocaAbre;
        if (FALANDO.equals(estado)) {
            // amplitude pseudo-voz: soma de senos, nunca totalmente fechada
            bocaAbre = 0.25f + 0.75f * Math.abs((float) (
                    0.6 * Math.sin(t * 11) + 0.4 * Math.sin(t * 17.3 + 1.2)));
        } else if (OUVINDO.equals(estado)) bocaAbre = 0.12f;
        else if (PENSANDO.equals(estado)) bocaAbre = 0.05f;
        else if (ERRO.equals(estado)) bocaAbre = 0f;
        else bocaAbre = 0.08f + 0.03f * (float) Math.sin(t * 1.4);

        float bocaY = cy + 205 * s;
        float bocaLarg = 150 * s;
        float bocaAlt = (14 + 62 * bocaAbre) * s;
        RectF boca = new RectF(cx - bocaLarg / 2, bocaY - bocaAlt / 2,
                cx + bocaLarg / 2, bocaY + bocaAlt / 2);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(8, 8, 10));
        cv.drawRoundRect(boca, 18 * s, 18 * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4 * s);
        p.setColor(Color.rgb(130, 136, 148));
        cv.drawRoundRect(boca, 18 * s, 18 * s, p);
        // dentes da grade + luz vermelha dentro quando falando
        if (FALANDO.equals(estado)) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) (90 + 120 * bocaAbre), 225, 6, 0));
            cv.drawRoundRect(new RectF(boca.left + 6 * s, boca.top + 5 * s,
                    boca.right - 6 * s, boca.bottom - 5 * s), 14 * s, 14 * s, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5 * s);
        p.setColor(Color.rgb(150, 156, 168));
        for (int i = -2; i <= 2; i++) {
            float x = cx + i * 28 * s;
            cv.drawLine(x, boca.top + 4 * s, x, boca.bottom - 4 * s, p);
        }

        // pensando: tres pontos acendendo em sequencia
        if (PENSANDO.equals(estado)) {
            for (int i = 0; i < 3; i++) {
                boolean aceso = ((agora / 350) % 3) == i;
                p.setStyle(Paint.Style.FILL);
                p.setColor(aceso ? MainActivity.VERMELHO : Color.rgb(70, 20, 20));
                cv.drawCircle(cx + (i - 1) * 44 * s, cy + 300 * s, 13 * s, p);
            }
        }

        desenharLegenda(cv, w, h, escala);
    }

    private void desenharLegenda(Canvas cv, float w, float h, float escala) {
        if (h <= 420) return;
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextSize(34 * Math.max(escala, 0.6f));
        p.setColor(ERRO.equals(estado) ? Color.rgb(255, 170, 0) : MainActivity.CINZA);
        String rotulo = legenda.isEmpty() ? rotuloEstado() : legenda;
        cv.drawText(rotulo, w / 2f, h - 36, p);
    }

    /** Modelo B: so os olhos vermelhos grandes, pulso/piscada por estado. */
    private void desenharSoOlhos(Canvas cv, float w, float h,
                                 long agora, double t, float pulso) {
        float cx = w / 2f, cy = h * 0.44f;
        float s = Math.min(w / 760f, h / 520f);
        boolean piscando = REPOUSO.equals(estado) && (agora % 4200) < 140;
        float abertura = piscando ? 0.06f
                : OUVINDO.equals(estado) ? 1.3f
                : PENSANDO.equals(estado) ? 0.5f
                : ERRO.equals(estado) ? 0.35f
                : FALANDO.equals(estado) ? 1f + 0.18f * pulso : 1f;
        float olharX = PENSANDO.equals(estado) ? (float) (40 * Math.sin(t * 2.6)) : 0;
        int olhoCor = ERRO.equals(estado)
                ? Color.rgb(140, 60, 10)
                : Color.rgb(255, (int) (25 + 65 * pulso), 18);
        // sobrancelha angular grande
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(26 * s);
        p.setColor(Color.rgb(52, 56, 64));
        float sobY = ERRO.equals(estado) ? -120 : -165;
        linha(cv, cx, cy, s, -320, sobY - 40, -60, sobY + 34);
        linha(cv, cx, cy, s, 320, sobY - 40, 60, sobY + 34);
        for (int lado = -1; lado <= 1; lado += 2) {
            float ex = cx + (lado * 185 + olharX) * s;
            float ey = cy;
            // halos em camadas (brilho)
            for (int camada = 3; camada >= 1; camada--) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb(26 + 22 * (4 - camada), 225, 6, 0));
                float rx = (120 + camada * 42) * s;
                float ry = (52 + camada * 20) * s * abertura;
                cv.drawOval(new RectF(ex - rx, ey - ry, ex + rx, ey + ry), p);
            }
            // fenda do olho (losango angular grande)
            Path olho = new Path();
            olho.moveTo(ex - 118 * s, ey);
            olho.lineTo(ex - 34 * s, ey - 40 * s * abertura);
            olho.lineTo(ex + 98 * s, ey - 24 * s * abertura);
            olho.lineTo(ex + 118 * s, ey + 12 * s * abertura);
            olho.lineTo(ex + 18 * s, ey + 36 * s * abertura);
            olho.lineTo(ex - 90 * s, ey + 24 * s * abertura);
            olho.close();
            p.setColor(olhoCor);
            cv.drawPath(olho, p);
            // nucleo claro no centro
            p.setColor(Color.rgb(255, 190, 170));
            cv.drawOval(new RectF(ex - 26 * s, ey - 9 * s * abertura,
                    ex + 26 * s, ey + 9 * s * abertura), p);
            if (ERRO.equals(estado)) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(12 * s);
                p.setColor(Color.rgb(255, 170, 0));
                cv.drawLine(ex - 52 * s, ey - 46 * s, ex + 52 * s, ey + 46 * s, p);
                cv.drawLine(ex + 52 * s, ey - 46 * s, ex - 52 * s, ey + 46 * s, p);
            }
        }
        // pensando: tres pontos embaixo dos olhos
        if (PENSANDO.equals(estado)) {
            for (int i = 0; i < 3; i++) {
                boolean aceso = ((agora / 350) % 3) == i;
                p.setStyle(Paint.Style.FILL);
                p.setColor(aceso ? MainActivity.VERMELHO : Color.rgb(70, 20, 20));
                cv.drawCircle(cx + (i - 1) * 60 * s, cy + 190 * s, 16 * s, p);
            }
        }
    }

    private String rotuloEstado() {
        switch (estado) {
            case OUVINDO: return "OUVINDO… pode falar, Marcio";
            case PENSANDO: return "PENSANDO…";
            case FALANDO: return "FALANDO";
            case ERRO: return "SEM PC / ERRO — sigo aqui, Marcio";
            default: return "ULTRON";
        }
    }

    private void linha(Canvas cv, float cx, float cy, float s,
                       float x1, float y1, float x2, float y2) {
        cv.drawLine(cx + x1 * s, cy + y1 * s, cx + x2 * s, cy + y2 * s, p);
    }
}
