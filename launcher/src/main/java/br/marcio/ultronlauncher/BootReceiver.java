package br.marcio.ultronlauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Ao ligar, abre a tela inicial Ultron (alem de ja ser o launcher). */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context contexto, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Intent i = new Intent(contexto, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            contexto.startActivity(i);
            WakeService.iniciarSeLigado(contexto);
            OverlayVozService.iniciar(contexto);
            InterfoneService.iniciar(contexto);
            PresencaService.iniciarSeLigada(contexto);
            Avisos.reagendarTodos(contexto);
            Pomodoro.agendar(contexto); // fase em andamento sobrevive ao reboot
            Sair.agendar(contexto); // hora de sair sobrevive ao reboot
            Sair.atualizarSeVelha(contexto);
        }
    }
}
