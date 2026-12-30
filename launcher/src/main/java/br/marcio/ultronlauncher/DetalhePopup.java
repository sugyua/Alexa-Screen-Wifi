package br.marcio.ultronlauncher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Item 24 - Pop-up de detalhe sem sair do hub.
 * O detalhe de dispositivo ja existia no CasaActivity (segurar favorito);
 * este modulo (a) da o fechamento automatico dele (sem toque = volta ao
 * repouso, nao fica preso aberto) e (b) oferece um pop-up generico p/
 * clima 5 dias / historico / automacoes, mesmo visual preto/vermelho.
 * Fecha: toque fora, botao FECHAR, voltar, ou timeout. Logica pura:
 * clamps de brilho/temperatura e decisao de timeout.
 */
final class DetalhePopup {
    private DetalhePopup() {}
    static final long TIMEOUT_MS = 90L * 1000;

    static int clampBrilhoPct(int pct) { return Math.max(1, Math.min(100, pct)); }
    static int clampTempC(int graus) { return Math.max(16, Math.min(30, graus)); }
    static boolean expirou(long abertoMs, long agoraMs, long timeoutMs) {
        return abertoMs > 0 && agoraMs - abertoMs >= timeoutMs;
    }

    /** Vigia de timeout p/ o overlay existente do CasaActivity. */
    static final class Vigia {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private long abertoMs = 0;
        private Runnable fechar;
        void abriu(Runnable aoFechar) {
            abertoMs = System.currentTimeMillis();
            fechar = aoFechar;
            handler.removeCallbacksAndMessages(null);
            handler.postDelayed(() -> {
                if (expirou(abertoMs, System.currentTimeMillis(), TIMEOUT_MS)
                        && fechar != null) fechar.run();
            }, TIMEOUT_MS);
        }
        void tocou() { abertoMs = System.currentTimeMillis(); }
        void fechou() {
            abertoMs = 0;
            handler.removeCallbacksAndMessages(null);
        }
    }

    /**
     * Pop-up generico sobre a activity: titulo + corpo (texto) + botoes
     * extras opcionais (rotulo/acao). Devolve o overlay p/ quem chamou
     * poder fechar; toque fora e FECHAR ja fecham sozinhos.
     */
    static FrameLayout mostrar(Activity a, String titulo, String corpo,
                               String[] rotulos, Runnable[] acoes) {
        FrameLayout overlay = new FrameLayout(a);
        overlay.setBackgroundColor(Color.parseColor("#CC000000"));
        LinearLayout painel = new LinearLayout(a);
        painel.setOrientation(LinearLayout.VERTICAL);
        painel.setPadding(44, 32, 44, 32);
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(Color.parseColor("#16161C"));
        fundo.setCornerRadius(28f);
        fundo.setStroke(2, MainActivity.VERMELHO);
        painel.setBackground(fundo);
        painel.setOnClickListener(v -> { });
        TextView t = new TextView(a);
        t.setText(titulo); t.setTextSize(34); t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        painel.addView(t);
        TextView c = new TextView(a);
        c.setText(corpo); c.setTextSize(24); c.setTextColor(Color.WHITE);
        c.setPadding(0, 14, 0, 14);
        painel.addView(c);
        if (rotulos != null) {
            for (int i = 0; i < rotulos.length; i++) {
                final Runnable acao = acoes != null && i < acoes.length
                        ? acoes[i] : null;
                Button b = botao(a, rotulos[i]);
                b.setOnClickListener(v -> { if (acao != null) acao.run(); });
                painel.addView(b);
            }
        }
        Button fechar = botao(a, "FECHAR");
        painel.addView(fechar);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(920, -2);
        lp.gravity = Gravity.CENTER;
        overlay.addView(painel, lp);
        View raiz = a.getWindow().getDecorView();
        if (raiz instanceof FrameLayout) {
            ((FrameLayout) raiz).addView(overlay,
                    new FrameLayout.LayoutParams(-1, -1));
        }
        Runnable fecha = () -> {
            if (overlay.getParent() instanceof FrameLayout)
                ((FrameLayout) overlay.getParent()).removeView(overlay);
        };
        overlay.setOnClickListener(v -> fecha.run());
        fechar.setOnClickListener(v -> fecha.run());
        new Handler(Looper.getMainLooper()).postDelayed(fecha, TIMEOUT_MS);
        return overlay;
    }

    private static Button botao(Activity a, String rotulo) {
        Button b = new Button(a);
        b.setText(rotulo); b.setTextSize(22); b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(MainActivity.fundoBotao());
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 72);
        lp.setMargins(0, 6, 0, 6);
        b.setLayoutParams(lp);
        return b;
    }
}
