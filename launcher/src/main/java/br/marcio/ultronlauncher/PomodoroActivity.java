package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/** Pomodoro Ultron tela cheia: anel grande, FOCO/PAUSA, presets e custom. */
public class PomodoroActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView faseTxt, tempoTxt, ciclosTxt, configTxt;
    private Anel anel;
    private Button btnPrincipal;
    // config escolhida antes de iniciar (presets/custom)
    private int focoEscolhido = 25 * 60;
    private int pausaEscolhida = 5 * 60;

    /** Anel de progresso desenhado a mao, legivel de longe. */
    static class Anel extends View {
        float fracao = 1f; // 1 = fase cheia, 0 = acabou
        int cor = MainActivity.VERMELHO;
        private final Paint tinta = new Paint(Paint.ANTI_ALIAS_FLAG);

        Anel(android.content.Context c) { super(c); }

        @Override protected void onDraw(Canvas cv) {
            super.onDraw(cv);
            float lado = Math.min(getWidth(), getHeight());
            float margem = 26f;
            RectF caixa = new RectF((getWidth() - lado) / 2 + margem, margem,
                    (getWidth() + lado) / 2 - margem, lado - margem);
            tinta.setStyle(Paint.Style.STROKE);
            tinta.setStrokeWidth(34f);
            tinta.setStrokeCap(Paint.Cap.ROUND);
            tinta.setColor(Color.parseColor("#2A2A2A"));
            cv.drawArc(caixa, 0, 360, false, tinta);
            tinta.setColor(cor);
            cv.drawArc(caixa, -90, 360 * Math.max(0f, Math.min(1f, fracao)),
                    false, tinta);
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);
        focoEscolhido = Pomodoro.focoSeg(this);
        pausaEscolhida = Pomodoro.pausaSeg(this);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.HORIZONTAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(40, 24, 40, 24);

        // esquerda: anel com tempo no meio
        android.widget.FrameLayout moldura = new android.widget.FrameLayout(this);
        anel = new Anel(this);
        moldura.addView(anel, new android.widget.FrameLayout.LayoutParams(-1, -1));
        LinearLayout centro = new LinearLayout(this);
        centro.setOrientation(LinearLayout.VERTICAL);
        centro.setGravity(Gravity.CENTER);
        faseTxt = texto("FOCO", 34, MainActivity.VERMELHO, true);
        faseTxt.setGravity(Gravity.CENTER);
        faseTxt.setLetterSpacing(0.3f);
        tempoTxt = texto("25:00", 92, Color.WHITE, true);
        tempoTxt.setGravity(Gravity.CENTER);
        ciclosTxt = texto("", 22, MainActivity.CINZA, false);
        ciclosTxt.setGravity(Gravity.CENTER);
        centro.addView(faseTxt);
        centro.addView(tempoTxt);
        centro.addView(ciclosTxt);
        android.widget.FrameLayout.LayoutParams lpCentro =
                new android.widget.FrameLayout.LayoutParams(-1, -1);
        moldura.addView(centro, lpCentro);
        raiz.addView(moldura, new LinearLayout.LayoutParams(620, -1));

        // direita: presets, custom e controles
        LinearLayout lado = new LinearLayout(this);
        lado.setOrientation(LinearLayout.VERTICAL);
        lado.setPadding(28, 0, 0, 0);
        TextView titulo = texto("POMODORO", 30, MainActivity.VERMELHO, true);
        titulo.setLetterSpacing(0.35f);
        lado.addView(titulo);
        configTxt = texto("", 22, Color.WHITE, false);
        lado.addView(configTxt);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        int[][] lista = {{15, 5}, {25, 5}, {50, 10}};
        for (int[] p : lista) {
            Button btn = botao(p[0] + "/" + p[1]);
            btn.setOnClickListener(v -> {
                focoEscolhido = p[0] * 60;
                pausaEscolhida = p[1] * 60;
                if (!Pomodoro.ativo(this)) atualizar();
            });
            presets.addView(btn, peso());
        }
        lado.addView(presets);

        LinearLayout custom = new LinearLayout(this);
        custom.setOrientation(LinearLayout.HORIZONTAL);
        Button menosFoco = botao("FOCO −5");
        menosFoco.setOnClickListener(v -> {
            focoEscolhido = Math.max(60, focoEscolhido - 5 * 60); atualizar();
        });
        Button maisFoco = botao("FOCO +5");
        maisFoco.setOnClickListener(v -> {
            focoEscolhido = Math.min(180 * 60, focoEscolhido + 5 * 60); atualizar();
        });
        Button menosPausa = botao("PAUSA −1");
        menosPausa.setOnClickListener(v -> {
            pausaEscolhida = Math.max(60, pausaEscolhida - 60); atualizar();
        });
        Button maisPausa = botao("PAUSA +1");
        maisPausa.setOnClickListener(v -> {
            pausaEscolhida = Math.min(60 * 60, pausaEscolhida + 60); atualizar();
        });
        custom.addView(menosFoco, peso());
        custom.addView(maisFoco, peso());
        custom.addView(menosPausa, peso());
        custom.addView(maisPausa, peso());
        lado.addView(custom);

        btnPrincipal = botao("INICIAR");
        btnPrincipal.setTextSize(26);
        btnPrincipal.setOnClickListener(v -> principal());
        lado.addView(btnPrincipal, altura(84));

        LinearLayout controles = new LinearLayout(this);
        controles.setOrientation(LinearLayout.HORIZONTAL);
        Button pular = botao("PULAR FASE");
        pular.setOnClickListener(v -> {
            if (Pomodoro.ativo(this)) {
                String nova = Pomodoro.avancar(this, false);
                Pomodoro.anunciar(this, nova);
                atualizar();
            }
        });
        Button encerrar = botao("ENCERRAR");
        encerrar.setOnClickListener(v -> {
            Pomodoro.encerrar(this);
            atualizar();
        });
        Button voltar = botao("VOLTAR");
        voltar.setOnClickListener(v -> finish());
        controles.addView(pular, peso());
        controles.addView(encerrar, peso());
        controles.addView(voltar, peso());
        lado.addView(controles);

        raiz.addView(lado, new LinearLayout.LayoutParams(0, -1, 1f));
        setContentView(raiz);

        aplicarIntent(getIntent());
        tique();
    }

    private void aplicarIntent(Intent i) {
        if (i == null) return;
        int teste = i.getIntExtra("teste_segundos", 0);
        if (teste > 0) {
            int pausaTeste = i.getIntExtra("pausa_segundos", 10);
            Pomodoro.iniciar(this, teste, pausaTeste);
            android.util.Log.i(Pomodoro.TAG,
                    "teste iniciado foco=" + teste + "s pausa=" + pausaTeste + "s");
        }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        aplicarIntent(i);
    }

    private void principal() {
        if (!Pomodoro.ativo(this)) {
            Pomodoro.iniciar(this, focoEscolhido, pausaEscolhida);
        } else if (Pomodoro.pausado(this)) {
            Pomodoro.continuar(this);
        } else {
            Pomodoro.pausar(this);
        }
        atualizar();
    }

    private void tique() {
        atualizar();
        handler.postDelayed(this::tique, 500);
    }

    private void atualizar() {
        boolean ativo = Pomodoro.ativo(this);
        String fase = ativo ? Pomodoro.fase(this) : "foco";
        long restante = ativo ? Pomodoro.restanteMs(this) : focoEscolhido * 1000L;
        long duracao = ativo ? Pomodoro.duracaoFaseMs(this) : focoEscolhido * 1000L;
        faseTxt.setText(ativo ? Pomodoro.rotuloFase(fase)
                + (Pomodoro.pausado(this) ? " · PAUSADO" : "") : "PRONTO?");
        faseTxt.setTextColor("foco".equals(fase)
                ? MainActivity.VERMELHO : Color.parseColor("#00C853"));
        tempoTxt.setText(Pomodoro.mmss(restante));
        anel.fracao = duracao > 0 ? (float) restante / duracao : 0f;
        anel.cor = "foco".equals(fase)
                ? MainActivity.VERMELHO : Color.parseColor("#00C853");
        anel.invalidate();
        ciclosTxt.setText(String.format(Locale.US,
                "ciclo %d · %d foco(s) hoje",
                ativo ? Pomodoro.cicloAtual(this) : 1, Pomodoro.ciclosHoje(this)));
        configTxt.setText(String.format(Locale.US,
                "Foco %d min · pausa %d min (4º ciclo: pausa longa %d min)",
                (ativo ? Pomodoro.focoSeg(this) : focoEscolhido) / 60,
                (ativo ? Pomodoro.pausaSeg(this) : pausaEscolhida) / 60,
                (ativo ? Pomodoro.pausaSeg(this) : pausaEscolhida) * 3 / 60));
        btnPrincipal.setText(!ativo ? "INICIAR"
                : Pomodoro.pausado(this) ? "CONTINUAR" : "PAUSAR");
    }

    private TextView texto(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button botao(String rotulo) {
        Button btn = new Button(this);
        btn.setText(rotulo);
        btn.setTextSize(20);
        btn.setPadding(0, 0, 0, 0);
        btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(MainActivity.fundoBotao());
        btn.setAllCaps(false);
        return btn;
    }

    private LinearLayout.LayoutParams peso() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 64, 1f);
        lp.setMargins(6, 8, 6, 8);
        return lp;
    }

    private LinearLayout.LayoutParams altura(int h) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, h);
        lp.setMargins(6, 10, 6, 10);
        return lp;
    }
}
