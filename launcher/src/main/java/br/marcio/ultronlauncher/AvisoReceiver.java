package br.marcio.ultronlauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** AlarmManager disparou: abre a tela cheia do aviso. */
public class AvisoReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context contexto, Intent intent) {
        long id = intent.getLongExtra("id", -1);
        Avisos.Aviso a = Avisos.buscar(contexto, id);
        if (a == null) return;
        Log.i(Avisos.TAG, "disparou '" + a.texto + "'");
        Intent i = new Intent(contexto, AvisoDisparoActivity.class);
        i.putExtra("id", a.id).putExtra("texto", a.texto).putExtra("tipo", a.tipo);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        contexto.startActivity(i);
    }
}
