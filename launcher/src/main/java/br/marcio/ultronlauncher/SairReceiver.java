package br.marcio.ultronlauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Dispara o aviso de sair (10 min antes / hora / teste) e reagenda. */
public class SairReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        String tipo = intent.getStringExtra("tipo");
        if (tipo == null) tipo = "sair";
        Log.i(Sair.TAG, "aviso disparado tipo=" + tipo);
        Intent i = new Intent(c, SairDisparoActivity.class);
        i.putExtra("tipo", tipo);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
        if (!"teste".equals(tipo)) {
            // proxima ocorrencia (amanha/proximo dia marcado)
            Sair.agendar(c);
            Sair.atualizarSeVelha(c);
        }
    }
}
