package br.marcio.ultronlauncher;

import android.content.Context;

/**
 * Item 39: estado otimista + confirmacao real. O botao nunca mente:
 * 1) UI mostra ja o valor esperado (otimista, marcado como pendente);
 * 2) comando executa;
 * 3) estado real e LIDO de volta (com 2-3 leituras espacadas, porque
 *    nuvem LG e lampada Tuya demoram a refletir);
 * 4) UI e corrigida para o real: CONFIRMADO (bateu), DIVERGENTE
 *    (aparelho esta em outro estado — ex.: LG aceitou HTTP 200 mas
 *    ignorou), SEM_LEITURA (nao deu p/ ler; mostra "?" com idade,
 *    nunca finge sucesso) ou FALHOU (comando lancou erro).
 *
 * Motor generico em Java puro (testavel seco); os ajudantes de luz/ar
 * no fim ligam o motor aos aparelhos reais. Quem chama roda fora da
 * thread de UI (o motor dorme entre leituras).
 */
public final class ConfirmacaoEstado {

    private ConfirmacaoEstado() { }

    public enum Desfecho { CONFIRMADO, DIVERGENTE, SEM_LEITURA, FALHOU }

    public interface Acao {
        void executar() throws Exception;
    }

    public interface Leitor<T> {
        /** Estado real lido; null = nao leu (rede/sem chave). */
        T ler() throws Exception;
    }

    public interface Ouvinte<T> {
        /** Valor otimista p/ pintar ja (com indicador de pendente). */
        void otimista(T esperado);
        /** Valor final honesto; real pode ser null em SEM_LEITURA/FALHOU. */
        void confirmado(Desfecho desfecho, T esperado, T real, long idadeMs);
    }

    public static final class Resultado<T> {
        public final Desfecho desfecho;
        public final T esperado;
        public final T real; // null se nao leu
        public final int leituras;
        public final long duracaoMs;
        public final String erro; // "" se nao houve

        Resultado(Desfecho d, T esperado, T real, int leituras,
                  long duracaoMs, String erro) {
            this.desfecho = d;
            this.esperado = esperado;
            this.real = real;
            this.leituras = leituras;
            this.duracaoMs = duracaoMs;
            this.erro = erro;
        }

        /** Texto curto e honesto p/ tela/voz. */
        public String texto(String rotulo) {
            switch (desfecho) {
                case CONFIRMADO:
                    return rotulo + ": confirmado (" + esperado + ").";
                case DIVERGENTE:
                    return rotulo + ": pedi " + esperado + ", mas o aparelho "
                            + "esta em " + real + ".";
                case SEM_LEITURA:
                    return rotulo + ": comando enviado, sem confirmacao de "
                            + "leitura (confere visualmente).";
                default:
                    return rotulo + ": nao deu" + (erro.isEmpty() ? "." : ": " + erro);
            }
        }
    }

    /** Esperas antes de cada leitura (ms). LG nuvem pede mais folga. */
    public static final long[] ESPERAS_LAN = {0, 350, 900}; // leitura imediata; Tuya LAN reflete rapido
    public static final long[] ESPERAS_NUVEM = {800, 2000, 3500};

    public static <T> Resultado<T> executar(T esperado, Acao acao,
                                            Leitor<T> leitor, long[] esperasMs,
                                            Ouvinte<T> ouvinte) {
        long inicio = System.currentTimeMillis();
        if (ouvinte != null) {
            try { ouvinte.otimista(esperado); } catch (Exception ignored) { }
        }
        try {
            acao.executar();
        } catch (Exception e) {
            Resultado<T> r = new Resultado<>(Desfecho.FALHOU, esperado, null, 0,
                    System.currentTimeMillis() - inicio,
                    e.getMessage() == null ? String.valueOf(e) : e.getMessage());
            avisar(ouvinte, r);
            return r;
        }
        T real = null;
        int leituras = 0;
        for (long espera : esperasMs) {
            if (espera > 0) {
                try { Thread.sleep(espera); }
                catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            leituras++;
            try {
                real = leitor.ler();
            } catch (Exception e) {
                real = null;
            }
            if (real != null && real.equals(esperado)) break;
            // divergente pode ser so atraso de reflexo: tenta de novo
            // ate acabar as esperas antes de declarar divergencia.
        }
        Desfecho d = real == null ? Desfecho.SEM_LEITURA
                : real.equals(esperado) ? Desfecho.CONFIRMADO
                : Desfecho.DIVERGENTE;
        Resultado<T> r = new Resultado<>(d, esperado, real, leituras,
                System.currentTimeMillis() - inicio, "");
        avisar(ouvinte, r);
        return r;
    }

    private static <T> void avisar(Ouvinte<T> ouvinte, Resultado<T> r) {
        if (ouvinte != null) {
            try {
                ouvinte.confirmado(r.desfecho, r.esperado, r.real, r.duracaoMs);
            } catch (Exception ignored) { }
        }
    }

    /**
     * Carimbo de leitura p/ UI nao mostrar dado velho como se fosse novo:
     * guarda valor + quando foi lido; idade/expiracao p/ chip "ha Xs".
     */
    public static final class Carimbo<T> {
        public final T valor;
        public final long lidoEmMs;

        public Carimbo(T valor, long lidoEmMs) {
            this.valor = valor;
            this.lidoEmMs = lidoEmMs;
        }

        public long idadeMs(long agoraMs) {
            return Math.max(0, agoraMs - lidoEmMs);
        }

        public boolean expirado(long agoraMs, long limiteMs) {
            return valor == null || idadeMs(agoraMs) > limiteMs;
        }

        public String textoIdade(long agoraMs) {
            return FilaCasa.textoIdadeMs(idadeMs(agoraMs));
        }
    }

    // ---------- ajudantes reais (uso seguro, sem mexer nas telas) ----------

    /** Liga/desliga a luz e confirma lendo o DP20 de volta. */
    public static Resultado<Boolean> luz(Context c, String comodo, boolean liga,
                                         Ouvinte<Boolean> ouvinte) {
        return executar(liga,
                () -> {
                    String r = LampadasTuya.controlarBruto(c, comodo,
                            new org.json.JSONObject().put("20", liga));
                    if (r != null && r.contains("sem chave"))
                        throw new Exception(r);
                },
                () -> LampadasTuya.estadoLigada(c, comodo),
                ESPERAS_LAN, ouvinte);
    }

    /** Liga/desliga o ar e confirma lendo o estado LG de volta. */
    public static Resultado<Boolean> ar(Context c, boolean liga,
                                        Ouvinte<Boolean> ouvinte) {
        return executar(liga,
                () -> ArLg.controlarUmaPropriedade(c, "operation",
                        "airConOperationMode", liga ? "POWER_ON" : "POWER_OFF"),
                () -> {
                    ArLg.Detalhe d = ArLg.detalhe(c, true);
                    return d.conhecido ? d.ligado : null;
                },
                ESPERAS_NUVEM, ouvinte);
    }
}
