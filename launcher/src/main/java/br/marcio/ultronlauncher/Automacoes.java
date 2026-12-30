package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Item 21 - Automacoes passivas SEGURAS.
 * TODAS desligadas por padrao; cada regra tem toggle proprio, histerese,
 * tempo minimo de condicao e cooldown. Sem sensor = sem acao (nunca
 * inventa umidade/temperatura). Regra errada e o risco: por isso nada
 * liga sozinho sem o Marcio ligar a regra na tela CASA (config).
 *  - ausencia -> apaga luzes (e, toggle separado, desliga o ar)
 *  - temperatura alta sustentada -> liga o ar no alvo (so se ligado)
 *  - umidade do banheiro alta -> so AVISO (sem exaustor nao ha o que ligar)
 * Logica pura em avaliar(); espelho em testes-secos/teste_lote_21_44.py.
 */
final class Automacoes {
    private Automacoes() {}
    static final String TAG = "UltronAutomacoes";

    static final class Config {
        boolean ausenciaLuzes = false;
        boolean ausenciaAr = false;
        boolean tempAr = false;
        boolean umidadeAviso = false;
        int ausenciaMin = 30;
        int ausenciaArMin = 60;
        double tempLimiarC = 29.0;
        int tempAlvoC = 23;
        double umidadeLimiarPct = 75.0;
        long cooldownMs = 30L * 60 * 1000;
    }

    /** Entrada; NaN / null = desconhecido (regra nao dispara). */
    static final class Entrada {
        long agoraMs;
        Boolean presencaConhecida;      // camera de presenca ligada?
        long ultimaPresencaMs;          // 0 = nunca
        double tempQuartoC = Double.NaN;
        double umidadeBanheiroPct = Double.NaN;
        Boolean arLigado;
        Boolean luzQuartoLigada, luzBanheiroLigada;
        boolean noturno;                // nao acende/liga nada no noturno
    }

    enum Acao { APAGAR_LUZES, DESLIGAR_AR, LIGAR_AR, AVISO_UMIDADE }

    /** Estado entre avaliacoes (condicao desde quando + cooldown). */
    static final class Estado {
        long tempAltaDesde = 0, umidadeAltaDesde = 0;
        long ultimaAcaoMs = 0;
        String ultimaAcao = "";
    }

    static final long CONDICAO_MIN_MS = 10L * 60 * 1000; // sustentada 10 min

    static List<Acao> avaliar(Config cfg, Entrada e, Estado st) {
        List<Acao> out = new ArrayList<>();
        if (cfg == null || e == null || st == null) return out;
        // histerese da condicao sustentada (temp/umidade)
        if (!Double.isNaN(e.tempQuartoC) && e.tempQuartoC >= cfg.tempLimiarC) {
            if (st.tempAltaDesde == 0) st.tempAltaDesde = e.agoraMs;
        } else if (Double.isNaN(e.tempQuartoC)
                || e.tempQuartoC < cfg.tempLimiarC - 1.0) {
            st.tempAltaDesde = 0; // cai 1C abaixo: zera (histerese)
        }
        if (!Double.isNaN(e.umidadeBanheiroPct)
                && e.umidadeBanheiroPct >= cfg.umidadeLimiarPct) {
            if (st.umidadeAltaDesde == 0) st.umidadeAltaDesde = e.agoraMs;
        } else if (Double.isNaN(e.umidadeBanheiroPct)
                || e.umidadeBanheiroPct < cfg.umidadeLimiarPct - 5.0) {
            st.umidadeAltaDesde = 0;
        }
        boolean cooldown = e.agoraMs - st.ultimaAcaoMs < cfg.cooldownMs
                && st.ultimaAcaoMs > 0;
        if (cooldown) return out;

        boolean ausenteConhecido = Boolean.TRUE.equals(e.presencaConhecida)
                && e.ultimaPresencaMs > 0;
        long ausenteMs = ausenteConhecido
                ? e.agoraMs - e.ultimaPresencaMs : -1;
        if (cfg.ausenciaLuzes && ausenteMs >= cfg.ausenciaMin * 60000L
                && (Boolean.TRUE.equals(e.luzQuartoLigada)
                    || Boolean.TRUE.equals(e.luzBanheiroLigada))) {
            out.add(Acao.APAGAR_LUZES);
        }
        if (cfg.ausenciaAr && ausenteMs >= cfg.ausenciaArMin * 60000L
                && Boolean.TRUE.equals(e.arLigado)) {
            out.add(Acao.DESLIGAR_AR);
        }
        if (cfg.tempAr && !e.noturno && st.tempAltaDesde > 0
                && e.agoraMs - st.tempAltaDesde >= CONDICAO_MIN_MS
                && Boolean.FALSE.equals(e.arLigado)) {
            out.add(Acao.LIGAR_AR);
        }
        if (cfg.umidadeAviso && st.umidadeAltaDesde > 0
                && e.agoraMs - st.umidadeAltaDesde >= CONDICAO_MIN_MS) {
            out.add(Acao.AVISO_UMIDADE);
        }
        if (!out.isEmpty()) {
            st.ultimaAcaoMs = e.agoraMs;
            st.ultimaAcao = out.toString();
        }
        return out;
    }

    // ---------- cola Android ----------
    private static final Estado ESTADO = new Estado();
    private static long ultimaAvaliacaoMs = 0;
    static volatile String ultimoResumo = "automações desligadas (padrão)";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }
    static Config config(Context c) {
        SharedPreferences p = prefs(c);
        Config cfg = new Config();
        cfg.ausenciaLuzes = p.getBoolean("auto_ausencia_luzes", false);
        cfg.ausenciaAr = p.getBoolean("auto_ausencia_ar", false);
        cfg.tempAr = p.getBoolean("auto_temp_ar", false);
        cfg.umidadeAviso = p.getBoolean("auto_umidade_aviso", false);
        return cfg;
    }
    static boolean algumaLigada(Context c) {
        Config g = config(c);
        return g.ausenciaLuzes || g.ausenciaAr || g.tempAr || g.umidadeAviso;
    }

    /** Chamado do tique (Main/Casa); no maximo 1x/min e so se houver regra on. */
    static synchronized void tique(Context c) {
        long agora = System.currentTimeMillis();
        if (agora - ultimaAvaliacaoMs < 60000L) return;
        ultimaAvaliacaoMs = agora;
        if (!algumaLigada(c)) return;
        final Context app = c.getApplicationContext();
        new Thread(() -> executar(app)).start();
    }

    private static void executar(Context c) {
        try {
            Entrada e = new Entrada();
            e.agoraMs = System.currentTimeMillis();
            e.presencaConhecida = PresencaService.ligada(c);
            e.ultimaPresencaMs = PresencaService.ultimaPresencaMs;
            e.noturno = Noturno.ativo;
            e.luzQuartoLigada = LampadasTuya.estadoLigada(c, "quarto");
            e.luzBanheiroLigada = LampadasTuya.estadoLigada(c, "banheiro");
            if (ArLg.temToken(c)) {
                ArLg.Detalhe d = ArLg.detalhe(c);
                if (d.conhecido) {
                    e.arLigado = d.ligado;
                    try { e.tempQuartoC = Double.parseDouble(
                            d.ambiente.replace(',', '.')); }
                    catch (Exception ignored) { }
                }
            }
            // umidade: sem sensor instalado hoje -> NaN -> regra nao dispara.
            // Quando houver (item 7 BLE), preencher de SensorBle aqui.
            Config cfg = config(c);
            List<Acao> acoes = avaliar(cfg, e, ESTADO);
            for (Acao a : acoes) {
                Log.i(TAG, "acao " + a + " temp=" + e.tempQuartoC
                        + " ausenteDesde=" + e.ultimaPresencaMs);
                switch (a) {
                    case APAGAR_LUZES:
                        if (Boolean.TRUE.equals(e.luzQuartoLigada))
                            LampadasTuya.ligar(c, "quarto", false);
                        if (Boolean.TRUE.equals(e.luzBanheiroLigada))
                            LampadasTuya.ligar(c, "banheiro", false);
                        break;
                    case DESLIGAR_AR: ArLg.desligar(c); break;
                    case LIGAR_AR:
                        ArLg.ligar(c);
                        ArLg.temperatura(c, cfg.tempAlvoC);
                        break;
                    case AVISO_UMIDADE: break; // so log/resumo (sem exaustor)
                }
            }
            ultimoResumo = acoes.isEmpty()
                    ? "automações ligadas, nada a fazer agora"
                    : "última ação: " + acoes + " (cooldown 30 min)";
        } catch (Exception ex) {
            Log.w(TAG, "avaliacao falhou (sem acao)", ex);
        }
    }
}
