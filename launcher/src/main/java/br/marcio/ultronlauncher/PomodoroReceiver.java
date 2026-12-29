package br.marcio.ultronlauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Fim de fase do Pomodoro: avanca, anuncia e abre a tela dele. */
public class PomodoroReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!Pomodoro.ativo(c) || Pomodoro.pausado(c)) return;
        if (Pomodoro.restanteMs(c) > 2000) { // alarme velho: reagenda
            Pomodoro.agendar(c);
            return;
        }
        String nova = Pomodoro.avancar(c, true);
        Log.i(Pomodoro.TAG, "troca de fase anunciada -> " + nova);
        Pomodoro.anunciar(c, nova);
        Intent tela = new Intent(c, PomodoroActivity.class);
        tela.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        c.startActivity(tela);
    }
}
