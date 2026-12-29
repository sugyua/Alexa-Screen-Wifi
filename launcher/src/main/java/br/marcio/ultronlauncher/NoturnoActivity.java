package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Configuracao do modo noturno: horario, relogio minimo, apagar agora. */
public class NoturnoActivity extends Activity {
    private TextView estado;
    private CheckBox ligado, relogioMinimo;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(64, 16, 64, 16);

        TextView titulo = texto("\uD83C\uDF19 MODO NOTURNO", 34,
                MainActivity.VERMELHO, true);
        raiz.addView(titulo);
        raiz.addView(texto("No horário, a tela apaga de verdade: preto "
                + "total e brilho zero. Acorda por toque, presença (se "
                + "ligada), falando \"Ultron\"/\"Alexa\" e em aviso/alarme. "
                + "Quarta tela continua 100%.", 24, Color.WHITE, false));

        ligado = new CheckBox(this);
        ligado.setText("Ligar modo noturno no horário");
        ligado.setTextSize(28);
        ligado.setTextColor(Color.WHITE);
        ligado.setChecked(Noturno.ligado(this));
        ligado.setOnCheckedChangeListener((v, on) -> {
            prefs().edit().putBoolean("noturno_ligado", on).apply();
            atualizar();
        });
        raiz.addView(ligado);

        raiz.addView(linhaHora("Apaga às", "noturno_inicio_min"));
        raiz.addView(linhaHora("Acende às", "noturno_fim_min"));

        relogioMinimo = new CheckBox(this);
        relogioMinimo.setText("Ao tocar na tela apagada, mostrar só um "
                + "relógio mínimo por 20s (toque de novo acorda de vez)");
        relogioMinimo.setTextSize(24);
        relogioMinimo.setTextColor(Color.WHITE);
        relogioMinimo.setChecked(Noturno.relogioMinimo(this));
        relogioMinimo.setOnCheckedChangeListener((v, on) ->
                prefs().edit().putBoolean("noturno_relogio_minimo", on).apply());
        raiz.addView(relogioMinimo);

        estado = texto("", 24, MainActivity.CINZA, false);
        raiz.addView(estado);

        LinearLayout botoes = new LinearLayout(this);
        botoes.setOrientation(LinearLayout.HORIZONTAL);
        Button apagar = botao("APAGAR AGORA");
        apagar.setOnClickListener(v -> {
            Noturno.apagarAgora();
            finish(); // volta p/ inicial, que apaga
        });
        botoes.addView(apagar, new LinearLayout.LayoutParams(0, 64, 1f));
        Button voltar = botao("< INÍCIO");
        voltar.setOnClickListener(v -> finish());
        botoes.addView(voltar, new LinearLayout.LayoutParams(0, 64, 1f));
        raiz.addView(botoes);

        setContentView(raiz);
        atualizar();
    }

    private LinearLayout linhaHora(String rotulo, String chave) {
        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        linha.setPadding(0, 8, 0, 8);
        TextView nome = texto(rotulo, 28, Color.WHITE, false);
        linha.addView(nome, new LinearLayout.LayoutParams(260, -2));
        TextView valor = texto("", 36, Color.WHITE, true);
        valor.setGravity(Gravity.CENTER);
        Runnable mostrar = () -> valor.setText(
                Noturno.hhmm(prefs().getInt(chave,
                        chave.contains("inicio") ? 23 * 60 : 7 * 60)));
        mostrar.run();
        Button menos = botao("−30min");
        menos.setOnClickListener(v -> {
            int atual = prefs().getInt(chave,
                    chave.contains("inicio") ? 23 * 60 : 7 * 60);
            prefs().edit().putInt(chave, (atual + 24 * 60 - 30) % (24 * 60)).apply();
            mostrar.run(); atualizar();
        });
        Button mais = botao("+30min");
        mais.setOnClickListener(v -> {
            int atual = prefs().getInt(chave,
                    chave.contains("inicio") ? 23 * 60 : 7 * 60);
            prefs().edit().putInt(chave, (atual + 30) % (24 * 60)).apply();
            mostrar.run(); atualizar();
        });
        linha.addView(menos, new LinearLayout.LayoutParams(220, 72));
        linha.addView(valor, new LinearLayout.LayoutParams(220, -2));
        linha.addView(mais, new LinearLayout.LayoutParams(220, 72));
        return linha;
    }

    private void atualizar() {
        estado.setText(Noturno.linhaInicial(this));
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("ultron", MODE_PRIVATE);
    }

    private TextView texto(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 5, 0, 5);
        return t;
    }

    private Button botao(String s) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setTextSize(24);
        btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(MainActivity.fundoBotao());
        btn.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 64);
        lp.setMargins(0, 8, 0, 0);
        btn.setLayoutParams(lp);
        return btn;
    }
}
