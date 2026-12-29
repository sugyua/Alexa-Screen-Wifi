package br.marcio.ultronlauncher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;

/**
 * Rosto animado em tela cheia, 2 modelos p/ ele escolher:
 * A) rosto inteiro (testa/queixo visiveis) e B) so os olhos grandes.
 * Botao MODELO alterna e salva nas prefs. Toque volta; segurar
 * alterna o estado (demonstracao). Extras: estado, legenda, modelo.
 */
public class RostoActivity extends Activity {
    private static final String[] ESTADOS = {
            RostoView.REPOUSO, RostoView.OUVINDO, RostoView.PENSANDO,
            RostoView.FALANDO, RostoView.ERRO, RostoView.DORMINDO};
    private RostoView rosto;
    private Button botaoModelo;
    private int indice = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        rosto = new RostoView(this);
        aplicar(getIntent());
        rosto.setOnClickListener(v -> finish());
        rosto.setOnLongClickListener(v -> {
            indice = (indice + 1) % ESTADOS.length;
            rosto.setEstado(ESTADOS[indice]);
            Log.i("UltronRosto", "segurar -> " + ESTADOS[indice]);
            return true;
        });

        botaoModelo = new Button(this);
        botaoModelo.setTextSize(22);
        botaoModelo.setTextColor(Color.WHITE);
        botaoModelo.setTypeface(Typeface.DEFAULT_BOLD);
        botaoModelo.setAllCaps(false);
        botaoModelo.setBackground(MainActivity.fundoBotao());
        botaoModelo.setPadding(30, 0, 30, 0);
        botaoModelo.setOnClickListener(v -> {
            String[] ms = RostoView.MODELOS;
            int i = 0;
            for (int k = 0; k < ms.length; k++)
                if (ms[k].equals(rosto.getModelo())) i = k;
            rosto.setModelo(ms[(i + 1) % ms.length]);
            pintarBotao();
        });
        pintarBotao();

        FrameLayout moldura = new FrameLayout(this);
        moldura.setBackgroundColor(Color.BLACK);
        moldura.addView(rosto, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, 84);
        lp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        lp.setMargins(0, 0, 36, 28);
        moldura.addView(botaoModelo, lp);
        setContentView(moldura);
        Log.i("UltronRosto", "tela aberta estado=" + rosto.getEstado()
                + " modelo=" + rosto.getModelo());
    }

    private void pintarBotao() {
        String nome;
        switch (rosto.getModelo()) {
            case RostoView.MODELO_GM: nome = "GEMINI ROSTO"; break;
            case RostoView.MODELO_CG_OLHOS: nome = "CHATGPT OLHOS"; break;
            case RostoView.MODELO_GM_OLHOS: nome = "GEMINI OLHOS"; break;
            default: nome = "CHATGPT ROSTO";
        }
        botaoModelo.setText("MODELO: " + nome + " (toque p/ trocar)");
    }

    private void aplicar(android.content.Intent i) {
        if (i == null) return;
        String modelo = i.getStringExtra("modelo");
        if (modelo != null) rosto.setModelo(modelo);
        String inicial = i.getStringExtra("estado");
        if (inicial != null) {
            rosto.setEstado(inicial);
            for (int k = 0; k < ESTADOS.length; k++)
                if (ESTADOS[k].equals(rosto.getEstado())) indice = k;
        }
        String legenda = i.getStringExtra("legenda");
        if (legenda != null) rosto.setLegenda(legenda);
    }

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        aplicar(i);
        pintarBotao();
    }
}
