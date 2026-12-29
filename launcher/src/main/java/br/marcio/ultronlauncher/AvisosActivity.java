package br.marcio.ultronlauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Central de avisos: timers rapidos, alarme/lembrete, lista local. */
public class AvisosActivity extends Activity {
    private LinearLayout lista;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);

        // gancho de teste (ADB): am start ... --el teste_segundos 20 --es teste_texto "..."
        long teste = getIntent().getLongExtra("teste_segundos", 0);
        if (teste > 0) {
            String t = getIntent().getStringExtra("teste_texto");
            Avisos.criar(this, t != null ? t : "Teste de aviso",
                    System.currentTimeMillis() + teste * 1000L, "timer", 0);
        }

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(48, 24, 48, 20);

        TextView titulo = new TextView(this);
        titulo.setText("⏰ AVISOS");
        titulo.setTextSize(36); titulo.setTextColor(MainActivity.VERMELHO);
        titulo.setTypeface(Typeface.DEFAULT_BOLD);
        raiz.addView(titulo);

        TextView sub = new TextView(this);
        sub.setText("Timer rápido (toque) ou alarme/lembrete com texto. Tudo fica salvo na Echo, mesmo sem PC.");
        sub.setTextSize(20); sub.setTextColor(MainActivity.CINZA);
        raiz.addView(sub);

        LinearLayout presets = new LinearLayout(this);
        presets.setPadding(0, 18, 0, 6);
        long[][] tempos = {{5, 5}, {10, 10}, {30, 30}, {60, 60}};
        for (long[] t : tempos) {
            final long min = t[0];
            presets.addView(botao(min >= 60 ? "1 HORA" : min + " MIN", v ->
                    pedirTexto("Timer de " + (min >= 60 ? "1 hora" : min + " min"),
                            "Timer " + (min >= 60 ? "1h" : min + "min"),
                            texto -> criar(texto, System.currentTimeMillis() + min * 60000L, "timer", 0))));
        }
        presets.addView(botao("AMANHÃ 8H", v -> {
            Calendar c = Calendar.getInstance();
            c.add(Calendar.DAY_OF_YEAR, 1);
            c.set(Calendar.HOUR_OF_DAY, 8); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0);
            pedirTexto("Lembrete amanhã às 8h", "Bom dia, Marcio",
                    texto -> criar(texto, c.getTimeInMillis(), "lembrete", 0));
        }));
        presets.addView(botao("NOVO ALARME", v -> novoAlarme()));
        raiz.addView(presets);

        ScrollView rolagem = new ScrollView(this);
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        rolagem.addView(lista);
        raiz.addView(rolagem, new LinearLayout.LayoutParams(-1, 0, 1f));

        Button voltar = botao("← VOLTAR", v -> finish());
        raiz.addView(voltar);
        setContentView(raiz);
        redesenhar();
    }

    private interface AoTexto { void ok(String texto); }

    private void pedirTexto(String titulo, String padrao, AoTexto cb) {
        EditText campo = new EditText(this);
        campo.setText(padrao);
        campo.setInputType(InputType.TYPE_CLASS_TEXT);
        campo.setSelection(campo.getText().length());
        new AlertDialog.Builder(this).setTitle(titulo).setView(campo)
                .setPositiveButton("Criar", (d, w) -> {
                    String t = campo.getText().toString().trim();
                    cb.ok(t.isEmpty() ? padrao : t);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private void novoAlarme() {
        Calendar agora = Calendar.getInstance();
        new TimePickerDialog(this, (view, hora, minuto) ->
                pedirTexto(String.format(Locale.getDefault(), "Alarme às %02d:%02d", hora, minuto),
                        "Alarme", texto -> {
                            String[] opcoes = {"Só uma vez", "Todo dia", "Seg a sex"};
                            new AlertDialog.Builder(this).setTitle("Repetir?")
                                    .setItems(opcoes, (d, qual) -> {
                                        int dias = qual == 1 ? 127 : qual == 2 ? 31 : 0;
                                        Calendar c = Calendar.getInstance();
                                        c.set(Calendar.HOUR_OF_DAY, hora);
                                        c.set(Calendar.MINUTE, minuto);
                                        c.set(Calendar.SECOND, 0);
                                        if (c.getTimeInMillis() <= System.currentTimeMillis()) {
                                            c.add(Calendar.DAY_OF_YEAR, 1);
                                        }
                                        if (dias != 0) {
                                            long q = Avisos.proximaOcorrencia(
                                                    c.getTimeInMillis() - 24L * 3600 * 1000, dias);
                                            criar(texto, Math.max(q, c.getTimeInMillis()), "alarme", dias);
                                        } else {
                                            criar(texto, c.getTimeInMillis(), "alarme", 0);
                                        }
                                    }).show();
                        }),
                agora.get(Calendar.HOUR_OF_DAY), agora.get(Calendar.MINUTE), true).show();
    }

    private void criar(String texto, long quando, String tipo, int dias) {
        Avisos.criar(this, texto, quando, tipo, dias);
        Toast.makeText(this, "Aviso criado: " + texto, Toast.LENGTH_SHORT).show();
        redesenhar();
    }

    private void redesenhar() {
        lista.removeAllViews();
        List<Avisos.Aviso> avisos = Avisos.listar(this);
        if (avisos.isEmpty()) {
            TextView vazio = new TextView(this);
            vazio.setText("Nenhum aviso. Crie um timer acima ou mande do PC (POST /api/aviso).");
            vazio.setTextSize(24); vazio.setTextColor(MainActivity.CINZA);
            vazio.setPadding(0, 24, 0, 0);
            lista.addView(vazio);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("EEE dd/MM HH:mm", new Locale("pt", "BR"));
        for (Avisos.Aviso a : avisos) {
            TextView item = new TextView(this);
            item.setText("⏰ " + fmt.format(a.quando) + Avisos.rotuloDias(a.dias)
                    + "  —  " + a.texto + "   (toque p/ apagar)");
            item.setTextSize(26); item.setTextColor(Color.WHITE);
            item.setBackground(MainActivity.fundoBotao());
            item.setPadding(24, 18, 24, 18);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, 8, 0, 8);
            item.setLayoutParams(lp);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setMessage("Apagar o aviso \"" + a.texto + "\"?")
                    .setPositiveButton("Apagar", (d, w) -> { Avisos.apagar(this, a.id); redesenhar(); })
                    .setNegativeButton("Manter", null).show());
            lista.addView(item);
        }
    }

    private Button botao(String rotulo, android.view.View.OnClickListener clique) {
        Button btn = new Button(this);
        btn.setText(rotulo); btn.setTextSize(16); btn.setSingleLine(true); btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD); btn.setAllCaps(false);
        btn.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 84, 1f);
        lp.setMargins(6, 6, 6, 6);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(clique);
        return btn;
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.imersivo(this);
        if (lista != null) redesenhar();
    }
}
