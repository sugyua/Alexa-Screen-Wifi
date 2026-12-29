package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Confirmacao grande do wake: "OUVINDO..." e segue p/ a tela de voz. */
public class OuvindoActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setGravity(Gravity.CENTER);

        TextView ponto = new TextView(this);
        ponto.setText("●");
        ponto.setTextSize(90); ponto.setTextColor(MainActivity.VERMELHO);
        ponto.setGravity(Gravity.CENTER);
        raiz.addView(ponto);

        TextView titulo = new TextView(this);
        titulo.setText("OUVINDO…");
        titulo.setTextSize(96); titulo.setTextColor(Color.WHITE);
        titulo.setTypeface(Typeface.DEFAULT_BOLD);
        titulo.setLetterSpacing(0.15f);
        titulo.setGravity(Gravity.CENTER);
        raiz.addView(titulo);

        TextView sub = new TextView(this);
        String ouvido = getIntent().getStringExtra("ouvido");
        sub.setText("Pode falar, Marcio" + (ouvido != null && !ouvido.isEmpty()
                ? "  (ouvi: \"" + ouvido + "\")" : ""));
        sub.setTextSize(32); sub.setTextColor(MainActivity.CINZA);
        sub.setGravity(Gravity.CENTER);
        raiz.addView(sub);
        setContentView(raiz);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Intent i = new Intent(this, PainelActivity.class);
            i.putExtra("aba", "ultron");
            i.putExtra("wake", true);
            startActivity(i);
            finish();
        }, 1100);
    }
}
