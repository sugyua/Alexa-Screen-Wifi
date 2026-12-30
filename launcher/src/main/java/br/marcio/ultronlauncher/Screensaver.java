package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Item 26 - Screensaver contextual (desligado por padrao).
 * Apos X min sem toque na inicial, entra um repouso bonito conforme o
 * contexto: musica tocando -> capa+hora; alerta de chuva -> clima;
 * noite -> relogio minimo; senao rosto+relogio+clima. Toque/presenca/
 * wake volta na hora. SEM anti burn-in perceptivel: nada de pixel
 * andando; o conteudo muda sozinho (minuto, faixa, clima).
 * Nunca entra: quarta tela (100% intacto), noturno ativo, aviso tocando.
 * Logica pura em deveEntrar()/conteudo().
 */
final class Screensaver {
    private Screensaver() {}
    enum Conteudo { RELOGIO_MINIMO, MUSICA, CLIMA, ROSTO }

    static final class Entrada {
        boolean ligado;
        long agoraMs, ultimaAtividadeMs;
        int ociosoMin = 5;
        boolean quartaTela, noturnoAtivo, avisoTocando;
        boolean musicaTocando, alertaChuva, noite;
    }

    static boolean deveEntrar(Entrada e) {
        if (e == null || !e.ligado) return false;
        if (e.quartaTela || e.noturnoAtivo || e.avisoTocando) return false;
        if (e.ultimaAtividadeMs <= 0) return false;
        return e.agoraMs - e.ultimaAtividadeMs >= e.ociosoMin * 60000L;
    }

    static Conteudo conteudo(Entrada e) {
        if (e.noite) return Conteudo.RELOGIO_MINIMO;
        if (e.musicaTocando) return Conteudo.MUSICA;
        if (e.alertaChuva) return Conteudo.CLIMA;
        return Conteudo.ROSTO;
    }

    // ---------- cola Android ----------
    static volatile long ultimaAtividadeMs = System.currentTimeMillis();
    static volatile boolean ativo = false;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }
    static boolean ligado(Context c) {
        return prefs(c).getBoolean("screensaver_ligado", false);
    }
    static int ociosoMin(Context c) {
        return Math.max(1, prefs(c).getInt("screensaver_ocioso_min", 5));
    }
    static void registrarAtividade() {
        ultimaAtividadeMs = System.currentTimeMillis();
    }
}
