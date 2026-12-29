package br.marcio.ultronlauncher;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

/**
 * Rosto animado em tela cheia. Toque volta; segurar alterna o estado
 * (demonstracao). Estado inicial vem do extra "estado" do intent.
 */
public class RostoActivity extends Activity {
    private static final String[] ESTADOS = {
            RostoView.REPOUSO, RostoView.OUVINDO, RostoView.PENSANDO,
            RostoView.FALANDO, RostoView.ERRO};
    private RostoView rosto;
    private int indice = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        rosto = new RostoView(this);
        String inicial = getIntent().getStringExtra("estado");
        if (inicial != null) {
            rosto.setEstado(inicial);
            for (int i = 0; i < ESTADOS.length; i++)
                if (ESTADOS[i].equals(rosto.getEstado())) indice = i;
        }
        String legenda = getIntent().getStringExtra("legenda");
        if (legenda != null) rosto.setLegenda(legenda);
        rosto.setOnClickListener(v -> finish());
        rosto.setOnLongClickListener(v -> {
            indice = (indice + 1) % ESTADOS.length;
            rosto.setEstado(ESTADOS[indice]);
            Log.i("UltronRosto", "segurar -> " + ESTADOS[indice]);
            return true;
        });
        setContentView(rosto);
        Log.i("UltronRosto", "tela aberta estado=" + rosto.getEstado());
    }

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        String e = i.getStringExtra("estado");
        if (e != null) rosto.setEstado(e);
    }
}
