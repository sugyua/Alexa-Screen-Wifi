package br.marcio.ultronlauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.util.Locale;

/** Overlay de voz: bolinha IA + transcricao, sobre qualquer tela
 *  (inclusive spacedesk/4a tela). Wake ou toque na bolinha ativa. */
public class OverlayVozService extends Service {
    static final String TAG = "UltronOverlay";
    static final String ACAO_ATIVAR = "br.marcio.ultronlauncher.OVERLAY_ATIVAR";
    static final String ACAO_TESTE = "br.marcio.ultronlauncher.OVERLAY_TESTE";
    static final String ACAO_TESTE_WAV = "br.marcio.ultronlauncher.OVERLAY_TESTE_WAV";
    enum Estado { REPOUSO, OUVINDO, PENSANDO, OK, ERRO }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Bolinha bolinha;
    private TextView legenda;
    private WindowManager.LayoutParams lpBola, lpLegenda;
    private volatile Estado estado = Estado.REPOUSO;
    private volatile boolean ouvindo = false;
    private Model modelo;
    private volatile Recognizer recQuente;
    private volatile double ultimoPicoDb = -99;

    static boolean podeSobrepor(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }
    static void iniciar(Context c) {
        if (!podeSobrepor(c)) return;
        try { c.startService(new Intent(c, OverlayVozService.class)); }
        catch (Exception e) { Log.w(TAG, "iniciar", e); }
    }
    static void ativar(Context c) {
        if (!podeSobrepor(c)) return;
        try { c.startService(new Intent(c, OverlayVozService.class).setAction(ACAO_ATIVAR)); }
        catch (Exception e) { Log.w(TAG, "ativar", e); }
    }
    /** Teste injetado: WAV 16kHz mono PCM16 no caminho, mesmo pipeline. */
    static void testarArquivo(Context c, String caminho) {
        try { c.startService(new Intent(c, OverlayVozService.class)
                .setAction(ACAO_TESTE_WAV).putExtra("caminho", caminho)); }
        catch (Exception e) { Log.w(TAG, "testarArquivo", e); }
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("overlay", "Overlay Ultron",
                NotificationManager.IMPORTANCE_MIN));
        startForeground(77, new Notification.Builder(this, "overlay")
                .setContentTitle("Ultron").setContentText("Bolinha de voz")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        bolinha = new Bolinha(this);
        bolinha.setOnClickListener(v -> { if (!ouvindo) ativarEscuta(); });
        legenda = new TextView(this);
        legenda.setTextColor(Color.WHITE); legenda.setTextSize(22);
        legenda.setGravity(Gravity.CENTER); legenda.setPadding(28, 16, 28, 16);
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(0xE6111111); fundo.setCornerRadius(28);
        fundo.setStroke(2, 0xFFFF2222); legenda.setBackground(fundo);
        int tipo = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        lpBola = new WindowManager.LayoutParams(64, 64, tipo, flags, PixelFormat.TRANSLUCENT);
        lpBola.gravity = Gravity.TOP | Gravity.END; lpBola.x = 18; lpBola.y = 18;
        lpLegenda = new WindowManager.LayoutParams(920,
                WindowManager.LayoutParams.WRAP_CONTENT, tipo, flags, PixelFormat.TRANSLUCENT);
        lpLegenda.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; lpLegenda.y = 26;
        try {
            wm.addView(bolinha, lpBola);
            legenda.setVisibility(View.GONE);
            wm.addView(legenda, lpLegenda);
        } catch (Exception e) { Log.e(TAG, "addView", e); }
        Log.i(TAG, "overlay no ar");
        // Pre-carrega o modelo Vosk JA (compartilhado com o wake): o 1o
        // toque nao pode gastar segundos carregando com a legenda
        // dizendo "pode falar" e o mic ainda fechado (bug 01/01 05:27).
        new Thread(() -> {
            try { garantirModelo(); recQuente = novoRecognizer();
                  Log.i(TAG, "modelo+recognizer quentes prontos"); }
            catch (Exception e) { Log.w(TAG, "pre-carga modelo", e); }
        }, "overlay-modelo").start();
    }

    private synchronized Model garantirModelo() throws Exception {
        if (modelo != null) return modelo;
        if (WakeService.modeloCompartilhado != null) {
            modelo = WakeService.modeloCompartilhado; return modelo;
        }
        File pasta = new File(getFilesDir(), "vosk-model-small-pt-0.3");
        if (!new File(pasta, "final.mdl").exists())
            throw new IllegalStateException("modelo de voz ainda nao baixado");
        long t0 = System.currentTimeMillis();
        modelo = new Model(pasta.getAbsolutePath());
        WakeService.modeloCompartilhado = modelo;
        Log.i(TAG, "modelo carregado em " + (System.currentTimeMillis() - t0) + "ms");
        return modelo;
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && ACAO_ATIVAR.equals(i.getAction()) && !ouvindo) ativarEscuta();
        if (i != null && ACAO_TESTE.equals(i.getAction())) {
            String t = i.getStringExtra("texto");
            mostrar(Estado.OUVINDO, t == null ? "ligar ar condicionado" : t);
            handler.postDelayed(() -> executar(t == null ? "ligar ar condicionado" : t), 900);
        }
        if (i != null && ACAO_TESTE_WAV.equals(i.getAction()) && !ouvindo) {
            ouvindo = true;
            String caminho = i.getStringExtra("caminho");
            mostrar(Estado.OUVINDO, "Ouvindo (teste)…");
            new Thread(() -> escutarArquivo(caminho), "overlay-teste-wav").start();
        }
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onDestroy() {
        ouvindo = false;
        try { wm.removeView(bolinha); wm.removeView(legenda); } catch (Exception ignored) {}
        modelo = null; // compartilhado com wake, nao fecha
        super.onDestroy();
    }

    private void mostrar(Estado e, String texto) {
        handler.post(() -> {
            estado = e;
            boolean grande = e != Estado.REPOUSO;
            lpBola.width = lpBola.height = grande ? 150 : 64;
            lpBola.gravity = grande ? Gravity.TOP | Gravity.CENTER_HORIZONTAL
                    : Gravity.TOP | Gravity.END;
            lpBola.x = grande ? 0 : 18; lpBola.y = grande ? 22 : 18;
            try { wm.updateViewLayout(bolinha, lpBola); } catch (Exception ignored) {}
            legenda.setVisibility(grande ? View.VISIBLE : View.GONE);
            if (texto != null) legenda.setText(texto);
            bolinha.invalidate();
        });
    }
    private void recolher(long depoisMs) {
        handler.postDelayed(() -> {
            mostrar(Estado.REPOUSO, null);
            startService(new Intent(this, WakeService.class).setAction(WakeService.ACAO_RETOMAR));
        }, depoisMs);
    }

    private void ativarEscuta() {
        ouvindo = true;
        startService(new Intent(this, WakeService.class).setAction(WakeService.ACAO_PAUSAR));
        // Honesto: so diz "pode falar" quando o mic estiver aberto.
        mostrar(Estado.PENSANDO, "Preparando…");
        new Thread(this::escutar, "overlay-voz").start();
    }

    private void bipe() {
        try {
            ToneGenerator tom = new ToneGenerator(AudioManager.STREAM_ALARM, 80);
            tom.startTone(ToneGenerator.TONE_PROP_BEEP, 150);
            handler.postDelayed(tom::release, 500);
        } catch (Exception ignored) {}
    }

    /** AGC: mic dela e baixo (ambiente -72dB, voz longe -50dB RMS).
     *  Ganho adaptativo p/ alvo -18dBFS, teto x32, suavizado. */
    private static class Agc {
        double ganho = 1; // x6 inicial clipava voz perto/alta e trocava o verbo
        double aplicar(byte[] buf, int n) {
            double soma = 0; int pico = 0;
            for (int k = 0; k + 1 < n; k += 2) {
                int v = (buf[k] & 0xff) | (buf[k + 1] << 8);
                soma += (double) v * v; pico = Math.max(pico, Math.abs(v));
            }
            double rms = Math.sqrt(soma / Math.max(1, n / 2));
            double rmsDb = rms > 0 ? 20 * Math.log10(rms / 32768.0) : -99;
            if (rmsDb > -62) { // so ajusta com sinal acima do ruido
                double alvo = Math.pow(10, (-26 - rmsDb) / 20.0);
                alvo = Math.max(1, Math.min(24, alvo));
                ganho += (alvo - ganho) * 0.6;
            }
            for (int k = 0; k + 1 < n; k += 2) {
                int v = (int) Math.round(((buf[k] & 0xff) | (buf[k + 1] << 8)) * ganho);
                v = Math.max(-32768, Math.min(32767, v));
                buf[k] = (byte) (v & 0xff); buf[k + 1] = (byte) ((v >> 8) & 0xff);
            }
            return rmsDb;
        }
    }

    private interface FonteFrames { byte[] proximo() throws Exception; }

    private void escutar() {
        String texto = "";
        AudioRecord mic = null; Recognizer rec = null;
        long t0 = System.currentTimeMillis();
        java.util.concurrent.BlockingQueue<byte[]> fila = null;
        try {
            long tr = System.currentTimeMillis();
            rec = recQuente; recQuente = null;
            if (rec == null) rec = novoRecognizer();
            Log.i(TAG, "recognizer em " + (System.currentTimeMillis()-tr) + "ms");
            FonteFrames fonte;
            byte[] pre = new byte[0];
            if (WakeService.micVivo) {
                // Mic unico do wake, ja capturando: sem rampa de 2o mic.
                // Assina ANTES do snapshot p/ nao perder frame entre eles;
                // duplicado de ~50ms no pre-roll e inofensivo.
                fila = WakeService.assinarOverlay();
                pre = WakeService.preRoll(1200);
                final java.util.concurrent.BlockingQueue<byte[]> q = fila;
                fonte = () -> q.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                Log.i(TAG, "mic do wake vivo, pre-roll " + pre.length + " bytes ("
                        + (pre.length / 32) + "ms) em "
                        + (System.currentTimeMillis() - t0) + "ms");
            } else {
                // Wake desligado: mic proprio, bipe so apos 1o frame real.
                int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(min, 16000));
                if (mic.getState() != AudioRecord.STATE_INITIALIZED)
                    throw new IllegalStateException("mic nao inicializou");
                try { AcousticEchoCanceler e = AcousticEchoCanceler.create(mic.getAudioSessionId());
                      if (e != null) e.setEnabled(false); } catch (Exception ignored) {}
                try { NoiseSuppressor e = NoiseSuppressor.create(mic.getAudioSessionId());
                      if (e != null) e.setEnabled(false); } catch (Exception ignored) {}
                try { AutomaticGainControl e = AutomaticGainControl.create(mic.getAudioSessionId());
                      if (e != null) e.setEnabled(false); } catch (Exception ignored) {}
                mic.startRecording();
                final AudioRecord m = mic;
                fonte = () -> {
                    byte[] b = new byte[1600];
                    int n = m.read(b, 0, b.length);
                    return n > 0 ? java.util.Arrays.copyOf(b, n) : null;
                };
                Log.i(TAG, "mic proprio aberto em " + (System.currentTimeMillis() - t0)
                        + "ms (bipe espera 1o frame)");
            }
            texto = capturar(rec, fonte, pre, t0);
        } catch (Exception e) {
            Log.e(TAG, "escutar", e);
            ouvindo = false;
            mostrar(Estado.ERRO, "\u2715 " + e.getMessage());
            recolher(3500); return;
        } finally {
            if (fila != null) WakeService.desassinarOverlay(fila);
            final AudioRecord m = mic;
            if (m != null) new Thread(() -> {
                try { m.stop(); } catch (Exception ignored) {} m.release();
            }, "overlay-fecha-mic").start();
            if (rec != null) rec.close();
        }
        new Thread(() -> { try { if (recQuente == null) recQuente = novoRecognizer(); }
            catch (Exception ignored) {} }, "overlay-rec-quente").start();
        concluir(texto);
    }

    /** Gramatica de comandos da casa: Vosk pequeno acerta muito mais
     *  restrito (provado offline 01/01: "liga o ar condicionado" exato). */
    private Recognizer novoRecognizer() throws Exception {
        String gramatica = "[\"desliga a luz do quarto\",\"liga a luz do quarto\","
                + "\"apaga a luz do quarto\",\"acende a luz do quarto\","
                + "\"desliga a luz do banheiro\",\"liga a luz do banheiro\","
                + "\"apaga a luz do banheiro\",\"acende a luz do banheiro\","
                + "\"desliga a luz da cozinha\",\"liga a luz da cozinha\","
                + "\"apaga a luz da cozinha\",\"acende a luz da cozinha\","
                + "\"liga o ar condicionado\",\"desliga o ar condicionado\","
                + "\"liga o ar\",\"desliga o ar\",\"ar em dezesseis graus\","
                + "\"ar em dezoito graus\",\"ar em vinte graus\","
                + "\"ar em vinte e dois graus\",\"ar em vinte e quatro graus\","
                + "\"liga o computador\",\"desliga o computador\","
                + "\"que horas sao\",\"[unk]\"]";
        try { return new Recognizer(garantirModelo(), 16000.0f, gramatica); }
        catch (Exception e) { return new Recognizer(garantirModelo(), 16000.0f); }
    }

    private byte[] pcmGravado;

    private String capturar(Recognizer rec, FonteFrames fonte, byte[] pre, long t0) {
        Agc agc = new Agc();
        java.io.ByteArrayOutputStream grav = new java.io.ByteArrayOutputStream();
        long inicio = System.currentTimeMillis(), ultimaMudanca = inicio, ultimoLog = 0;
        long ultimaVoz = 0; int iniVoz = -1, fimVoz = 0;
        String texto = "", parcialAnterior = "";
        double picoDb = -99;
        boolean bipeFeito = false, logVoz = false, logParcial = false;
        int preOff = 0;
        while (System.currentTimeMillis() - inicio < 10000) {
            byte[] buf; boolean doPre = preOff < pre.length;
            if (doPre) {
                int n0 = Math.min(1600, pre.length - preOff);
                buf = java.util.Arrays.copyOfRange(pre, preOff, preOff + n0);
                preOff += n0;
            } else {
                try { buf = fonte.proximo(); } catch (Exception e) { buf = null; }
                if (buf == null || buf.length == 0) {
                    long agora0 = System.currentTimeMillis();
                    if (texto.isEmpty() && picoDb < -58 && agora0 - inicio > 5000) break;
                    continue;
                }
                if (!bipeFeito) {
                    // Bipe SO com mic realmente capturando (1o frame vivo
                    // na mao), nunca no startRecording (rampa do HAL).
                    bipeFeito = true;
                    Log.i(TAG, "1o frame vivo em " + (System.currentTimeMillis() - t0)
                            + "ms; bipe agora");
                    mostrar(Estado.OUVINDO, "Ouvindo\u2026 pode falar");
                    bipe();
                }
            }
            int n = buf.length;
            double rmsDb = agc.aplicar(buf, n);
            if (rmsDb > -58) { ultimaVoz = System.currentTimeMillis();
                if (!doPre && !logVoz) { logVoz = true;
                    Log.i(TAG, "1a voz util em " + (ultimaVoz - t0) + "ms rms="
                            + Math.round(rmsDb) + "dB"); }
                if (iniVoz < 0) iniVoz = Math.max(0, grav.size() - 9600);
                fimVoz = grav.size() + n + 4800; }
            grav.write(buf, 0, n);
            picoDb = Math.max(picoDb, rmsDb);
            long agora = System.currentTimeMillis();
            if (agora - ultimoLog > 1000) {
                ultimoLog = agora;
                Log.i(TAG, "escuta rms=" + Math.round(rmsDb) + "dB pico="
                        + Math.round(picoDb) + "dB ganho=x" + Math.round(agc.ganho));
            }
            try {
                if (rec.acceptWaveForm(buf, n)) {
                    String t = new JSONObject(rec.getResult()).optString("text", "").trim();
                    Log.i(TAG, "final: \"" + t + "\"");
                    if (t.length() >= 3) { texto = t; mostrar(Estado.OUVINDO, texto); break; }
                    if (!t.isEmpty() && texto.isEmpty()) texto = t;
                } else {
                    String par = new JSONObject(rec.getPartialResult())
                            .optString("partial", "").trim();
                    if (!par.isEmpty() && !par.equals(parcialAnterior)) {
                        parcialAnterior = par; ultimaMudanca = agora; texto = par;
                        Log.i(TAG, "parcial: \"" + par + "\" em "
                                + (agora - t0) + "ms" + (doPre ? " (pre-roll)" : ""));
                        logParcial = true;
                        mostrar(Estado.OUVINDO, par);
                    }
                }
            } catch (Exception ignored) {}
            // Parcial confiante (intent casa completo) + 350ms estavel:
            // executa sem esperar o final do Vosk (media +800ms).
            if (!doPre && casaIntentCompleto(texto) && agora - ultimaMudanca > 350
                    && ultimaVoz > 0 && agora - ultimaVoz > 300) {
                Log.i(TAG, "parcial confiante, executando ja: \"" + texto + "\"");
                break;
            }
            // silencio apos fala: 700ms (era 1600)
            if (!doPre && !texto.isEmpty() && agora - ultimaMudanca > 700 && rmsDb < -58) break;
            // ninguem falou: encerra em 5s (era 15s) sem fallback Gemini
            if (!doPre && texto.isEmpty() && picoDb < -58 && agora - inicio > 5000) break;
            // ouviu som mas nao virou texto: 2,5s apos o som, fallback ja
            if (!doPre && texto.isEmpty() && ultimaVoz > 0 && agora - ultimaVoz > 2500) break;
        }
        if (texto.length() < 3) {
            try {
                String t = new JSONObject(rec.getFinalResult()).optString("text", "").trim();
                Log.i(TAG, "finalResult: \"" + t + "\" pico=" + Math.round(picoDb) + "dB");
                if (t.length() > texto.length()) texto = t;
            } catch (Exception ignored) {}
        }
        ultimoPicoDb = picoDb;
        byte[] tudo = grav.toByteArray();
        // Gemini so recebe o trecho com voz (+-300ms): upload menor, mais rapido
        pcmGravado = iniVoz >= 0
            ? java.util.Arrays.copyOfRange(tudo, iniVoz, Math.min(tudo.length, fimVoz))
            : tudo;
        Log.i(TAG, "escuta fim texto=\"" + texto + "\" pico=" + Math.round(picoDb)
                + "dB ganho=x" + Math.round(agc.ganho));
        return texto;
    }

    /** Teste injetado sem mic: WAV 16k mono PCM16 -> mesmo AGC+Vosk. */
    private void escutarArquivo(String caminho) {
        String texto = "";
        Recognizer rec = null;
        try {
            rec = novoRecognizer();
            byte[] dados = java.nio.file.Files.readAllBytes(new File(caminho).toPath());
            int ini = 44; // cabecalho WAV padrao
            Agc agc = new Agc();
            byte[] buf = new byte[3200];
            for (int off = ini; off < dados.length; off += buf.length) {
                int n = Math.min(buf.length, dados.length - off);
                System.arraycopy(dados, off, buf, 0, n);
                agc.aplicar(buf, n);
                if (rec.acceptWaveForm(buf, n)) {
                    String t = new JSONObject(rec.getResult()).optString("text", "").trim();
                    if (!t.isEmpty()) texto = t;
                } else {
                    String par = new JSONObject(rec.getPartialResult())
                            .optString("partial", "").trim();
                    if (!par.isEmpty()) { texto = par; mostrar(Estado.OUVINDO, par); }
                }
            }
            String t = new JSONObject(rec.getFinalResult()).optString("text", "").trim();
            if (t.length() > texto.length()) texto = t;
            Log.i(TAG, "teste wav texto=\"" + texto + "\"");
        } catch (Exception e) {
            Log.e(TAG, "escutarArquivo", e);
            ouvindo = false;
            mostrar(Estado.ERRO, "✕ teste: " + e.getMessage());
            recolher(3500); return;
        } finally { if (rec != null) rec.close(); }
        concluir(texto);
    }

    private void concluir(String texto) {
        ouvindo = false;
        String t = texto == null ? "" : texto.trim();
        // Vosk fraco: se nao casa intent da casa, Gemini ouve o audio.
        if (pcmGravado != null && pcmGravado.length > 16000
                && ultimoPicoDb > -58 && !casaIntent(t)) {
            mostrar(Estado.PENSANDO, t.isEmpty() ? "Ouvindo de novo…" : t);
            byte[] wav = wav16k(pcmGravado);
            pcmGravado = null;
            new Thread(() -> {
                long tg0 = System.currentTimeMillis();
                String tg = CerebroGemini.transcreverAudio(this, wav);
                Log.i(TAG, "gemini fallback em " + (System.currentTimeMillis()-tg0) + "ms");
                Log.i(TAG, "gemini ouviu: \"" + tg + "\" (vosk: \"" + t + "\")");
                if (tg != null && tg.trim().length() >= 3) executar(tg.trim());
                else if (t.length() >= 3) executar(t);
                else {
                    mostrar(Estado.ERRO, "✕ Nao ouvi nada — toque e fale apos o bipe");
                    recolher(3500);
                }
            }, "overlay-gemini-audio").start();
            return;
        }
        pcmGravado = null;
        if (t.length() < 3) {
            mostrar(Estado.ERRO, "✕ Nao ouvi nada — toque e fale apos o bipe");
            recolher(3500);
        } else executar(t);
    }

    private boolean casaIntentCompleto(String t) {
        if (t == null) return false;
        String b = t.toLowerCase(Locale.ROOT);
        boolean verbo = b.contains("liga") || b.contains("desliga")
                || b.contains("apaga") || b.contains("acende");
        if (!verbo && !b.contains("graus")) return false;
        if (b.contains("luz")) return b.contains("quarto") || b.contains("banheiro")
                || b.contains("cozinha");
        return b.contains("ar") || b.contains("computador");
    }
    private boolean casaIntent(String t) {
        String b = t.toLowerCase(Locale.ROOT);
        return (b.contains("luz") || b.contains("ar") || b.contains("computador"))
                && (b.contains("liga") || b.contains("desliga")
                    || b.contains("apaga") || b.contains("acende") || b.contains("graus"));
    }

    private static byte[] wav16k(byte[] pcm) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        try {
            o.write("RIFF".getBytes("US-ASCII")); put32(o, 36 + pcm.length);
            o.write("WAVEfmt ".getBytes("US-ASCII")); put32(o, 16);
            put16(o, 1); put16(o, 1); put32(o, 16000); put32(o, 32000);
            put16(o, 2); put16(o, 16);
            o.write("data".getBytes("US-ASCII")); put32(o, pcm.length);
            o.write(pcm);
        } catch (Exception ignored) {}
        return o.toByteArray();
    }
    private static void put32(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xff); o.write((v >> 8) & 0xff);
        o.write((v >> 16) & 0xff); o.write((v >> 24) & 0xff);
    }
    private static void put16(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xff); o.write((v >> 8) & 0xff);
    }

    private void executar(String texto) {
        mostrar(Estado.PENSANDO, texto);
        long te0 = System.currentTimeMillis();
        new Thread(() -> {
            String r;
            try {
                r = PcControl.comandoVoz(this, texto);
                if (r == null) r = LampadasTuya.comandoVoz(this, texto);
                if (r == null) r = ArLg.comandoVoz(this, texto);
                if (r == null) r = CerebroGemini.perguntar(this, texto);
            } catch (Exception e) { r = "Erro: " + e.getMessage(); }
            String baixo = (r == null ? "" : r).toLowerCase(Locale.ROOT);
            boolean erro = r == null || baixo.contains("erro") || baixo.contains("falha")
                    || baixo.contains("nao consegui") || baixo.contains("não consegui")
                    || baixo.contains("indispon") || baixo.contains("sem chave")
                    || baixo.contains("fora do wi");
            Log.i(TAG, "comando='" + texto + "' ok=" + !erro + " em "
                    + (System.currentTimeMillis()-te0) + "ms");
            mostrar(erro ? Estado.ERRO : Estado.OK,
                    texto + "\n" + (erro ? "✕ " : "✓ ") + (r == null ? "sem resposta" : r));
            recolher(3000);
        }, "overlay-executar").start();
    }

    private class Bolinha extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Bolinha(Context c) { super(c); }
        @Override protected void onDraw(Canvas cv) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - 4;
            long t = System.currentTimeMillis();
            if (estado == Estado.OUVINDO || estado == Estado.PENSANDO) {
                float pulso = 1f + 0.10f * (float) Math.sin(t / 180.0);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5);
                p.setColor(estado == Estado.OUVINDO ? 0xFFFF2222 : 0xFFFFB300);
                cv.drawCircle(cx, cy, r * pulso * 0.92f, p);
                postInvalidateDelayed(60);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(estado == Estado.OK ? 0xFF1DB954
                    : estado == Estado.ERRO ? 0xFFD32F2F : 0xFF161616);
            cv.drawCircle(cx, cy, r * 0.82f, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0xFFFF2222);
            cv.drawCircle(cx, cy, r * 0.82f, p);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            String simbolo = estado == Estado.OK ? "✓" : estado == Estado.ERRO ? "✕"
                    : estado == Estado.PENSANDO ? "…" : "◉";
            p.setTextSize(r * 0.95f);
            cv.drawText(simbolo, cx, cy + r * 0.34f, p);
        }
    }
}
