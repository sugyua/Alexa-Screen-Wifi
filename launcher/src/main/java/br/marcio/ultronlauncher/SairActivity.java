package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Configuracao da hora de sair, NA Echo: destino, hora de chegar,
 * dias, margem, meio. Salvar busca a rota e mostra a hora de sair.
 */
public class SairActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private EditText campoDestino, campoChegada;
    private TextView resultado;
    private Button botaoAtivo, botaoMeio, botaoMargem;
    private final Button[] botoesDia = new Button[7];
    private int diasSel, margemSel;
    private String meioSel;

    private SharedPreferences prefs() {
        return getSharedPreferences("ultron", MODE_PRIVATE);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);
        diasSel = Sair.dias(this);
        margemSel = Sair.margemMin(this);
        meioSel = Sair.meio(this);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(56, 26, 56, 20);

        TextView titulo = texto("🚪 HORA DE SAIR", 40, MainActivity.VERMELHO, true);
        raiz.addView(titulo);
        raiz.addView(texto("Origem: Penha Circular · rota livre do mapa, "
                + "sem trânsito ao vivo — a margem cobre o atraso.",
                20, MainActivity.CINZA, false));

        LinearLayout linha1 = linha();
        linha1.addView(texto("Destino:  ", 26, Color.WHITE, true));
        campoDestino = new EditText(this);
        campoDestino.setText(Sair.destino(this));
        campoDestino.setHint("ex.: Avenida Brasil 1000, Rio de Janeiro");
        campoDestino.setTextSize(26);
        campoDestino.setTextColor(Color.WHITE);
        campoDestino.setHintTextColor(MainActivity.CINZA);
        linha1.addView(campoDestino, new LinearLayout.LayoutParams(0, -2, 1f));
        raiz.addView(linha1);

        LinearLayout linha2 = linha();
        linha2.addView(texto("Preciso chegar às:  ", 26, Color.WHITE, true));
        campoChegada = new EditText(this);
        campoChegada.setText(String.format(Locale.US, "%02d:%02d",
                Sair.chegadaMin(this) / 60, Sair.chegadaMin(this) % 60));
        campoChegada.setInputType(InputType.TYPE_CLASS_DATETIME
                | InputType.TYPE_DATETIME_VARIATION_TIME);
        campoChegada.setTextSize(30);
        campoChegada.setTextColor(Color.WHITE);
        linha2.addView(campoChegada, new LinearLayout.LayoutParams(220, -2));
        botaoMeio = botao("Meio: " + Sair.rotuloMeio(meioSel), v -> {
            meioSel = "carro".equals(meioSel) ? "onibus"
                    : "onibus".equals(meioSel) ? "pe" : "carro";
            botaoMeio.setText("Meio: " + Sair.rotuloMeio(meioSel));
        });
        linha2.addView(botaoMeio);
        botaoMargem = botao("Margem: " + margemSel + " min", v -> {
            margemSel = margemSel >= 60 ? 0 : margemSel + 5;
            botaoMargem.setText("Margem: " + margemSel + " min");
        });
        linha2.addView(botaoMargem);
        raiz.addView(linha2);

        LinearLayout linhaDias = linha();
        linhaDias.addView(texto("Dias:  ", 26, Color.WHITE, true));
        for (int i = 0; i < 7; i++) {
            final int bit = i;
            botoesDia[i] = botao(Sair.DIAS_CURTO[i], v -> {
                diasSel ^= (1 << bit);
                pintarDias();
            });
            linhaDias.addView(botoesDia[i]);
        }
        raiz.addView(linhaDias);
        pintarDias();

        LinearLayout linhaAcoes = linha();
        botaoAtivo = botao("", v -> {
            boolean novo = !Sair.ativo(this);
            prefs().edit().putBoolean("sair_ativo", novo).apply();
            Sair.agendar(this);
            pintarAtivo();
            mostrarResultado();
        });
        linhaAcoes.addView(botaoAtivo);
        linhaAcoes.addView(botao("SALVAR E CALCULAR", v -> salvar()));
        linhaAcoes.addView(botao("VOLTAR", v -> finish()));
        raiz.addView(linhaAcoes);
        pintarAtivo();

        resultado = texto("", 28, Color.WHITE, false);
        resultado.setPadding(0, 22, 0, 0);
        raiz.addView(resultado);
        setContentView(raiz);
        mostrarResultado();
    }

    private LinearLayout linha() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, 14, 0, 0);
        return l;
    }

    private TextView texto(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button botao(String rotulo, android.view.View.OnClickListener clique) {
        Button btn = new Button(this);
        btn.setText(rotulo);
        btn.setTextSize(24);
        btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setAllCaps(false);
        btn.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, 84);
        lp.setMargins(8, 0, 8, 0);
        btn.setLayoutParams(lp);
        btn.setPadding(28, 0, 28, 0);
        btn.setOnClickListener(clique);
        return btn;
    }

    private void pintarDias() {
        for (int i = 0; i < 7; i++) {
            botoesDia[i].setTextColor((diasSel & (1 << i)) != 0
                    ? MainActivity.VERMELHO : MainActivity.CINZA);
        }
    }

    private void pintarAtivo() {
        botaoAtivo.setText(Sair.ativo(this) ? "ATIVO (toque desliga)"
                : "DESLIGADO (toque liga)");
        botaoAtivo.setTextColor(Sair.ativo(this)
                ? MainActivity.VERMELHO : MainActivity.CINZA);
    }

    private void salvar() {
        String destino = campoDestino.getText().toString().trim();
        int chegada = lerHora(campoChegada.getText().toString().trim());
        if (destino.isEmpty() || chegada < 0) {
            resultado.setText("Preenche o destino e a hora de chegar (ex.: 08:00).");
            return;
        }
        prefs().edit()
                .putString("sair_destino", destino)
                .putInt("sair_chegada_min", chegada)
                .putInt("sair_dias", diasSel)
                .putInt("sair_margem_min", margemSel)
                .putString("sair_meio", meioSel)
                .apply();
        resultado.setText("Buscando a rota no mapa…");
        Sair.atualizarRota(this, new Sair.Pronto() {
            public void ok(String resumo) {
                handler.post(() -> mostrarResultado());
            }
            public void erro(String msg) {
                handler.post(() -> resultado.setText(
                        "Não consegui calcular: " + msg
                        + "\nConfere o destino/internet e tenta de novo."));
            }
        });
    }

    private int lerHora(String s) {
        try {
            String[] p = s.split(":");
            int h = Integer.parseInt(p[0].trim());
            int m = Integer.parseInt(p[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (Exception e) {
            return -1;
        }
    }

    private void mostrarResultado() {
        if (Sair.trajetoMin(this) < 0) {
            resultado.setText(Sair.destino(this).isEmpty()
                    ? "Ainda não configurado: escreve o destino, a hora de "
                            + "chegar e toca SALVAR E CALCULAR."
                    : "Destino salvo, falta calcular a rota (SALVAR E CALCULAR).");
            return;
        }
        long sair = Sair.proximaSaidaMs(this);
        String cab = Sair.ativo(this) && sair > 0
                ? "Sair " + new SimpleDateFormat("EEE HH:mm", new Locale("pt", "BR"))
                        .format(new Date(sair)) + " (aviso 10 min antes e na hora)"
                : "DESLIGADO — liga no botão acima p/ avisar";
        resultado.setText(cab
                + "\nTrajeto ~" + Sair.trajetoMin(this) + " min ("
                + Sair.rotuloMeio(Sair.meio(this)) + ", sem trânsito ao vivo)"
                + " + margem " + Sair.margemMin(this) + " min"
                + "\nDestino achado: " + Sair.destinoAchado(this));
    }
}
