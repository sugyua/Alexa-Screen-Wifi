package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** Confirmacao do wake: rosto em estado "ouvindo" e segue p/ a tela de voz. */
public class OuvindoActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Noturno.acordar(this, "wake", 15);
        MainActivity.imersivo(this);
        RostoView rosto = new RostoView(this);
        rosto.setEstado(RostoView.OUVINDO);
        String ouvido = getIntent().getStringExtra("ouvido");
        rosto.setLegenda("OUVINDO… pode falar, Marcio"
                + (ouvido != null && !ouvido.isEmpty() ? "  (ouvi: \"" + ouvido + "\")" : ""));
        setContentView(rosto);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Intent i = new Intent(this, PainelActivity.class);
            i.putExtra("aba", "ultron");
            i.putExtra("wake", true);
            startActivity(i);
            finish();
        }, 1400);
    }
}
