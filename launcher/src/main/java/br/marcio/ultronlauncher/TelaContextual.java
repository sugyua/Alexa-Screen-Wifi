package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;

import java.util.Calendar;

/**
 * Hub dos itens 21/26/42 na tela inicial: 1 chamada no tique do
 * MainActivity (gancho minimo, conflito facil de resolver na integracao).
 * Nao mexe em brilho: quarta tela 100% e noturno seguem nos donos deles
 * (QuartaTelaBrilho/Brilho/Noturno).
 */
final class TelaContextual {
    private TelaContextual() {}

    static void tique(Activity a) {
        Automacoes.tique(a);
        Clima5.atualizarSeVelho(a);
        if (Screensaver.ativo) return;
        Screensaver.Entrada e = new Screensaver.Entrada();
        e.ligado = Screensaver.ligado(a);
        e.agoraMs = System.currentTimeMillis();
        e.ultimaAtividadeMs = Screensaver.ultimaAtividadeMs;
        e.ociosoMin = Screensaver.ociosoMin(a);
        e.quartaTela = Brilho.quartaTelaAtiva;
        e.noturnoAtivo = Noturno.ativo || Noturno.deveApagar(a);
        int hora = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        e.noite = hora >= 23 || hora < 6;
        if (Screensaver.deveEntrar(e)) {
            a.startActivity(new Intent(a, ScreensaverActivity.class));
        }
    }
}
