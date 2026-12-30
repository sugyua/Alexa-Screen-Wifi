package br.marcio.ultronlauncher;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Item 40: fila unica de comandos da casa (luz/ar/PC) com retry,
 * backoff exponencial com jitter, coalescencia e idade do dado.
 *
 * Por que fila unica e sequencial: lampada Tuya aceita 1 conexao local
 * por vez e a LG tem cota de chamadas (erro 1314); comandos sao curtos
 * (timeouts proprios), entao serializar evita colisao sem travar a UI
 * (quem chama so enfileira; resultado vem por callback).
 *
 * Regras de seguranca:
 * - Retry SO em comando marcado repetivel (idempotente: ligar,
 *   desligar, temperatura, brilho). Alternar/toggle NUNCA repete:
 *   repetir um toggle que na verdade aplicou desfaz o pedido.
 * - Comando velho nao executa: se ficou na fila alem da validade
 *   (padrao 60s), expira sem rodar. Ligar a luz 10 min depois porque
 *   a rede voltou e pior que nao ligar.
 * - Coalescencia: slider de brilho/temperatura enfileira com a mesma
 *   chave; o pendente antigo e substituido pelo novo (vale o ultimo).
 *
 * Java puro (sem Android) de proposito: testavel seco fora da Echo.
 * Relogio e dormidor injetaveis p/ teste deterministico.
 */
public final class FilaCasa {

    public interface Comando {
        /** Executa; devolve texto de resultado ou lanca em falha. */
        String executar() throws Exception;
    }

    public interface Ouvinte {
        void terminou(Pedido p);
    }

    public interface Relogio {
        long agoraMs();
    }

    public interface Dormidor {
        void dormir(long ms) throws InterruptedException;
    }

    public enum Estado { PENDENTE, EXECUTANDO, OK, FALHOU, EXPIRADO, CANCELADO, SUBSTITUIDO }

    public static final class Pedido {
        public final String rotulo;
        public final boolean repetivel;
        public final String chaveCoalesce; // null = nao coalesce
        public final long validadeMs;
        public volatile long enfileiradoEmMs;
        Comando comando;
        Ouvinte ouvinte;
        public volatile Estado estado = Estado.PENDENTE;
        public volatile int tentativas = 0;
        public volatile String resultado = "";
        public volatile long terminouEmMs = 0;

        Pedido(String rotulo, Comando comando, boolean repetivel,
               String chaveCoalesce, long validadeMs, Ouvinte ouvinte,
               long agoraMs) {
            this.rotulo = rotulo;
            this.comando = comando;
            this.repetivel = repetivel;
            this.chaveCoalesce = chaveCoalesce;
            this.validadeMs = validadeMs;
            this.ouvinte = ouvinte;
            this.enfileiradoEmMs = agoraMs;
        }

        /** Idade do dado: quanto tempo o pedido tem (ou levou). */
        public long idadeMs(long agoraMs) {
            long fim = terminouEmMs > 0 ? terminouEmMs : agoraMs;
            return Math.max(0, fim - enfileiradoEmMs);
        }

        public String textoIdade(long agoraMs) {
            return textoIdadeMs(idadeMs(agoraMs));
        }
    }

    /** "agora", "ha 12s", "ha 3min", "ha 2h" — p/ chip de idade do dado. */
    public static String textoIdadeMs(long ms) {
        if (ms < 1500) return "agora";
        long s = ms / 1000;
        if (s < 60) return "ha " + s + "s";
        long min = s / 60;
        if (min < 60) return "ha " + min + "min";
        return "ha " + (min / 60) + "h";
    }

    /** Backoff: base * 2^(tentativa-1), teto, + jitter de ate 25%. */
    static long backoffMs(int tentativa, long baseMs, long tetoMs, double jitter01) {
        long v = baseMs << Math.min(10, Math.max(0, tentativa - 1));
        if (v > tetoMs || v < 0) v = tetoMs;
        long jitter = (long) (v * 0.25 * Math.max(0, Math.min(1, jitter01)));
        return v + jitter;
    }

    private final int maxTentativas;
    private final long baseBackoffMs;
    private final long tetoBackoffMs;
    private final Relogio relogio;
    private final Dormidor dormidor;
    private final List<Pedido> fila = new ArrayList<>();
    private Thread trabalhador;
    private volatile boolean rodando = false;

    /** Fila padrao da casa: 3 tentativas, backoff 800ms..15s. */
    public FilaCasa() {
        this(3, 800, 15000,
                System::currentTimeMillis,
                Thread::sleep);
    }

    FilaCasa(int maxTentativas, long baseBackoffMs, long tetoBackoffMs,
             Relogio relogio, Dormidor dormidor) {
        this.maxTentativas = Math.max(1, maxTentativas);
        this.baseBackoffMs = baseBackoffMs;
        this.tetoBackoffMs = tetoBackoffMs;
        this.relogio = relogio;
        this.dormidor = dormidor;
    }

    private static final FilaCasa UNICA = new FilaCasa();

    /** Instancia unica do app (todos os comandos da casa passam aqui). */
    public static FilaCasa unica() {
        return UNICA;
    }

    public Pedido enfileirar(String rotulo, Comando comando, boolean repetivel,
                             Ouvinte ouvinte) {
        return enfileirar(rotulo, comando, repetivel, null, 60000, ouvinte);
    }

    public synchronized Pedido enfileirar(String rotulo, Comando comando,
                                          boolean repetivel, String chaveCoalesce,
                                          long validadeMs, Ouvinte ouvinte) {
        Pedido novo = new Pedido(rotulo, comando, repetivel, chaveCoalesce,
                validadeMs, ouvinte, relogio.agoraMs());
        if (chaveCoalesce != null) {
            for (Pedido p : fila) {
                if (p.estado == Estado.PENDENTE
                        && chaveCoalesce.equals(p.chaveCoalesce)) {
                    // vale o ultimo valor; mantem a posicao na fila e
                    // renova a idade (slider continuo nao expira)
                    p.comando = comando;
                    p.ouvinte = ouvinte;
                    p.estado = Estado.PENDENTE;
                    p.enfileiradoEmMs = relogio.agoraMs();
                    return p;
                }
            }
        }
        fila.add(novo);
        garantirTrabalhador();
        notifyAll();
        return novo;
    }

    public synchronized boolean cancelar(Pedido p) {
        if (p != null && p.estado == Estado.PENDENTE) {
            p.estado = Estado.CANCELADO;
            p.resultado = "cancelado antes de executar";
            p.terminouEmMs = relogio.agoraMs();
            fila.remove(p);
            avisar(p);
            return true;
        }
        return false;
    }

    public synchronized int pendentes() {
        int n = 0;
        for (Pedido p : fila) if (p.estado == Estado.PENDENTE) n++;
        return n;
    }

    /** Resumo legivel da fila (diagnostico/chip), com idade de cada um. */
    public synchronized String resumo() {
        if (fila.isEmpty()) return "fila vazia";
        long agora = relogio.agoraMs();
        StringBuilder sb = new StringBuilder();
        for (Pedido p : fila) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(p.rotulo).append(" [").append(p.estado)
                    .append(", ").append(p.textoIdade(agora)).append("]");
        }
        return sb.toString();
    }

    private void garantirTrabalhador() {
        if (trabalhador == null || !trabalhador.isAlive()) {
            rodando = true;
            trabalhador = new Thread(this::laco, "FilaCasa");
            trabalhador.setDaemon(true);
            trabalhador.start();
        }
    }

    /** Para o trabalhador (teste/desligamento); pedidos pendentes ficam. */
    public synchronized void parar() {
        rodando = false;
        notifyAll();
    }

    private void laco() {
        while (true) {
            Pedido p;
            synchronized (this) {
                while (rodando && fila.isEmpty()) {
                    try { wait(5000); } catch (InterruptedException e) { return; }
                }
                if (!rodando) return;
                p = fila.get(0);
            }
            executar(p);
            synchronized (this) {
                fila.remove(p);
            }
            avisar(p);
        }
    }

    private void avisar(Pedido p) {
        Ouvinte o = p.ouvinte;
        if (o != null) {
            try { o.terminou(p); } catch (Exception ignored) { }
        }
    }

    /** Falha definitiva (sem chave, token invalido): retry nao ajuda. */
    public static final class NaoRepetir extends Exception {
        public NaoRepetir(String msg) { super(msg); }
    }

    private static final ThreadLocal<Boolean> NA_FILA = new ThreadLocal<>();

    /**
     * Enfileira e aguarda o desfecho (p/ chamadores sincronos atuais:
     * telas/voz ja rodam fora da thread de UI). Se ja estamos no
     * trabalhador da fila, executa direto — enfileirar de dentro
     * travaria a fila esperando ela mesma.
     */
    public String executarEAguardar(String rotulo, boolean repetivel,
                                    String chaveCoalesce, Comando comando)
            throws Exception {
        if (Boolean.TRUE.equals(NA_FILA.get())) return comando.executar();
        final Object trava = new Object();
        Pedido p = enfileirar(rotulo, comando, repetivel, chaveCoalesce,
                60000, pedido -> {
                    synchronized (trava) { trava.notifyAll(); }
                });
        synchronized (trava) {
            while (p.estado == Estado.PENDENTE || p.estado == Estado.EXECUTANDO) {
                trava.wait(1000);
            }
        }
        if (p.estado == Estado.OK) return p.resultado;
        throw new Exception(p.resultado.isEmpty()
                ? p.estado.name() : p.resultado);
    }

    private void executar(Pedido p) {
        if (p.idadeMs(relogio.agoraMs()) > p.validadeMs) {
            p.estado = Estado.EXPIRADO;
            p.resultado = "expirou na fila (" + p.textoIdade(relogio.agoraMs())
                    + ") sem executar";
            p.terminouEmMs = relogio.agoraMs();
            return;
        }
        p.estado = Estado.EXECUTANDO;
        int limite = p.repetivel ? maxTentativas : 1;
        Exception ultimoErro = null;
        for (int t = 1; t <= limite; t++) {
            p.tentativas = t;
            try {
                NA_FILA.set(Boolean.TRUE);
                String r;
                try {
                    r = p.comando.executar();
                } finally {
                    NA_FILA.remove();
                }
                p.resultado = r == null ? "" : r;
                p.estado = Estado.OK;
                p.terminouEmMs = relogio.agoraMs();
                return;
            } catch (Exception e) {
                ultimoErro = e;
                if (e instanceof NaoRepetir) break;
                if (t < limite) {
                    long espera = backoffMs(t, baseBackoffMs, tetoBackoffMs,
                            ThreadLocalRandom.current().nextDouble());
                    // nao dorme alem da validade do pedido
                    long restante = p.validadeMs - p.idadeMs(relogio.agoraMs());
                    if (restante <= 0) break;
                    try {
                        dormidor.dormir(Math.min(espera, restante));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    if (p.idadeMs(relogio.agoraMs()) > p.validadeMs) {
                        p.estado = Estado.EXPIRADO;
                        p.resultado = "expirou entre tentativas sem confirmar";
                        p.terminouEmMs = relogio.agoraMs();
                        return;
                    }
                }
            }
        }
        p.estado = Estado.FALHOU;
        p.resultado = "falhou apos " + p.tentativas + " tentativa(s)"
                + (ultimoErro != null && ultimoErro.getMessage() != null
                   ? ": " + ultimoErro.getMessage() : "");
        p.terminouEmMs = relogio.agoraMs();
    }
}
