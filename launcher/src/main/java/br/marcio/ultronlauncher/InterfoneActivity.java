package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.io.FileInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Tela do interfone: toca a mensagem alto (audio ou TTS grave), mostra
 * quem/quando e grava a resposta de volta p/ o celular/PC.
 * Mic so grava com o indicador vermelho aceso; audio temporario no cache,
 * apagado depois de enviar. Nada sai da rede de casa.
 */
public class InterfoneActivity extends Activity implements TextToSpeech.OnInitListener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView cabecalho, corpo, estado;
    private VideoView video;
    private Button btnResponder;
    private MediaPlayer tocador;
    private MediaRecorder gravador;
    private File arquivoResposta;
    private boolean gravando = false;
    private TextToSpeech tts;
    private String de = "", texto = "", arquivo = "", tipo = "";
    private boolean ttsPronto = false, falou = false;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Noturno.acordar(this, "interfone", 15);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        aplicarIntent(getIntent());

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setGravity(Gravity.CENTER);
        raiz.setPadding(64, 32, 64, 32);

        cabecalho = textoView("📢 INTERFONE", 40, MainActivity.VERMELHO, true);
        raiz.addView(cabecalho);
        corpo = textoView("", 44, Color.WHITE, true);
        corpo.setPadding(0, 24, 0, 8);
        raiz.addView(corpo);
        video = new VideoView(this);
        video.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(960, 420);
        vlp.gravity = Gravity.CENTER;
        video.setLayoutParams(vlp);
        raiz.addView(video);
        estado = textoView("", 26, MainActivity.CINZA, false);
        estado.setPadding(0, 8, 0, 24);
        raiz.addView(estado);

        LinearLayout linha1 = linha();
        linha1.addView(botao("▶ OUVIR DE NOVO", v -> tocar()));
        btnResponder = botao("🎙 RESPONDER", v -> alternarGravacao());
        linha1.addView(btnResponder);
        raiz.addView(linha1);

        String[][] rapidas = {{"Já vou", "Ok", "Um minuto"},
                {"Agora não", "Não ouvi, repete?", "Vem aqui"}};
        for (String[] grupo : rapidas) {
            LinearLayout linhaRapida = linha();
            for (String rapida : grupo) {
                linhaRapida.addView(botao(rapida, v -> enviarTexto(rapida)));
            }
            raiz.addView(linhaRapida);
        }
        LinearLayout linhaFechar = linha();
        linhaFechar.addView(botao("FECHAR", v -> finish()));
        raiz.addView(linhaFechar);
        setContentView(raiz);

        // mic e da resposta: pausa o wake (indicador mostra o motivo)
        if (WakeService.ligado(this)) {
            startService(new Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_PAUSAR));
        }
        tts = new TextToSpeech(this, this);
        mostrar();
        tocar();

        agendarTesteGravacao(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        aplicarIntent(i);
        falou = false;
        mostrar();
        tocar();
        agendarTesteGravacao(i);
    }

    private void agendarTesteGravacao(Intent i) {
        int testeGravar = i != null ? i.getIntExtra("teste_gravar_segundos", 0) : 0;
        if (testeGravar > 0) {
            handler.postDelayed(() -> {
                comecarGravacao();
                handler.postDelayed(this::pararEEnviar, testeGravar * 1000L);
            }, 1500);
        }
    }

    private void aplicarIntent(Intent i) {
        if (i == null) return;
        de = valor(i.getStringExtra("de"), de);
        tipo = valor(i.getStringExtra("tipo"), tipo);
        texto = valor(i.getStringExtra("texto"), texto);
        arquivo = valor(i.getStringExtra("arquivo"), arquivo);
        String quando = i.getStringExtra("quando");
        if (quando == null || quando.isEmpty()) {
            quando = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
        }
        if (cabecalho != null) {
            cabecalho.setText("📢 INTERFONE — " + (de.isEmpty() ? "casa" : de) + " · " + quando);
        }
    }

    private static String valor(String novo, String atual) {
        return novo != null ? novo : (atual != null ? atual : "");
    }

    private void mostrar() {
        if (de.isEmpty() && texto.isEmpty() && arquivo.isEmpty()) {
            corpo.setText("Interfone da casa");
            estado.setText("No celular ou PC, abre o endereço do PC + /interfone\n"
                    + "pra falar com esta Echo. Responde aqui no botão RESPONDER.");
        } else if (!texto.isEmpty()) {
            corpo.setText(texto);
        } else if ("video".equals(tipo)) {
            corpo.setText("Vídeo de " + (de.isEmpty() ? "casa" : de));
        } else {
            corpo.setText("Mensagem de voz de " + (de.isEmpty() ? "casa" : de));
        }
    }

    /** Toca alto: audio recebido ou TTS grave do texto. */
    private void tocar() {
        if ("video".equals(tipo) && !arquivo.isEmpty()) {
            pararTocador();
            video.setVisibility(android.view.View.VISIBLE);
            video.setVideoPath(arquivo);
            video.setOnPreparedListener(mp -> {
                mp.setVolume(1f, 1f);
                video.start();
                estado.setText("▶ Tocando vídeo de " + de + "…");
                Log.i(InterfoneService.TAG, "tocando video do interfone de " + de);
            });
            video.setOnCompletionListener(mp ->
                    estado.setText("Vídeo assistido. Responde no botão RESPONDER."));
            video.setOnErrorListener((mp, what, extra) -> {
                estado.setText("Não consegui tocar esse vídeo (formato? mp4 funciona).");
                Log.w(InterfoneService.TAG, "erro video what=" + what);
                return true;
            });
        } else if ("audio".equals(tipo) && !arquivo.isEmpty()) {
            try {
                pararTocador();
                AudioManager am = getSystemService(AudioManager.class);
                am.setStreamVolume(AudioManager.STREAM_ALARM,
                        am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
                tocador = new MediaPlayer();
                tocador.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                tocador.setDataSource(arquivo);
                tocador.setOnPreparedListener(mp -> {
                    mp.start();
                    Log.i(InterfoneService.TAG, "tocando audio do interfone de " + de);
                    estado.setText("🔊 Tocando mensagem de " + de + "…");
                });
                tocador.setOnCompletionListener(mp -> {
                    estado.setText("Mensagem ouvida. Responde no botão RESPONDER.");
                    Log.i(InterfoneService.TAG, "audio do interfone terminou");
                });
                tocador.setOnErrorListener((mp, what, extra) -> {
                    estado.setText("Não consegui tocar esse áudio (formato?).");
                    Log.w(InterfoneService.TAG, "erro tocando audio what=" + what);
                    return true;
                });
                tocador.prepareAsync();
            } catch (Exception e) {
                Log.w(InterfoneService.TAG, "tocar audio falhou", e);
                estado.setText("Não consegui tocar esse áudio.");
            }
        } else if ("texto".equals(tipo) && !texto.isEmpty()) {
            falarTexto();
        }
    }

    private void falarTexto() {
        if (!ttsPronto) return; // onInit chama de novo
        tts.speak("Interfone de " + (de.isEmpty() ? "casa" : de) + ". " + texto,
                TextToSpeech.QUEUE_FLUSH, null, "interfone");
        falou = true;
        estado.setText("🔊 Falando a mensagem de " + de + "…");
        Log.i(InterfoneService.TAG, "TTS falando interfone de " + de + ": " + texto);
    }

    @Override public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) {
            Log.w(InterfoneService.TAG, "TTS falhou status=" + status);
            return;
        }
        tts.setLanguage(new Locale("pt", "BR"));
        tts.setPitch(0.55f);
        tts.setSpeechRate(0.95f);
        ttsPronto = true;
        if ("texto".equals(tipo) && !falou) falarTexto();
    }

    // ---------- resposta gravada ----------

    private void alternarGravacao() {
        if (gravando) pararEEnviar();
        else comecarGravacao();
    }

    private void comecarGravacao() {
        if (gravando) return;
        try {
            pararTocador();
            arquivoResposta = new File(getCacheDir(), "interfone-resposta.m4a");
            gravador = new MediaRecorder();
            gravador.setAudioSource(MediaRecorder.AudioSource.MIC);
            gravador.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            gravador.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            gravador.setAudioSamplingRate(44100);
            gravador.setAudioEncodingBitRate(96000);
            gravador.setOutputFile(arquivoResposta.getAbsolutePath());
            gravador.setMaxDuration(60000);
            gravador.setOnInfoListener((mr, what, extra) -> {
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    pararEEnviar();
                }
            });
            gravador.prepare();
            gravador.start();
            gravando = true;
            Log.i(InterfoneService.TAG, "GRAVANDO resposta (mic ligado, indicador aceso)");
            piscarIndicador();
        } catch (Exception e) {
            Log.w(InterfoneService.TAG, "gravar falhou", e);
            estado.setText("Microfone ocupado/indisponível agora.");
            gravando = false;
        }
    }

    private void piscarIndicador() {
        if (!gravando) return;
        boolean aceso = btnResponder.getText().toString().startsWith("●");
        btnResponder.setText(aceso ? "○ GRAVANDO… TOQUE P/ ENVIAR"
                                   : "● GRAVANDO… TOQUE P/ ENVIAR");
        estado.setText("● Microfone gravando — toque em GRAVANDO pra enviar.");
        estado.setTextColor(MainActivity.VERMELHO);
        handler.postDelayed(this::piscarIndicador, 600);
    }

    private void pararEEnviar() {
        if (!gravando) return;
        gravando = false;
        btnResponder.setText("🎙 RESPONDER");
        estado.setTextColor(MainActivity.CINZA);
        try {
            gravador.stop();
        } catch (Exception e) {
            Log.w(InterfoneService.TAG, "parar gravacao", e);
        }
        gravador.release();
        gravador = null;
        long bytes = arquivoResposta != null ? arquivoResposta.length() : 0;
        Log.i(InterfoneService.TAG, "resposta gravada bytes=" + bytes);
        if (bytes < 1000) {
            estado.setText("Gravação curta demais — tenta de novo.");
            return;
        }
        estado.setText("Enviando resposta…");
        new Thread(() -> {
            boolean ok = enviarArquivo(arquivoResposta);
            if (arquivoResposta != null) arquivoResposta.delete();
            handler.post(() -> estado.setText(ok
                    ? "✅ Resposta enviada — toca no celular/PC."
                    : "PC desligado: resposta não enviada."));
            Log.i(InterfoneService.TAG, "resposta enviada ok=" + ok);
        }, "interfone-envia").start();
    }

    private boolean enviarArquivo(File f) {
        String pc = WakeService.prefs(this).getString("pc_url", "");
        if (pc.isEmpty() || f == null) return false;
        try {
            HttpURLConnection c = (HttpURLConnection)
                    new URL(pc + "/api/interfone/resposta?de=Echo").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(5000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Content-Type", "audio/mp4");
            c.setFixedLengthStreamingMode(f.length());
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) c.getOutputStream().write(buf, 0, n);
            }
            int codigo = c.getResponseCode();
            c.disconnect();
            return codigo == 200;
        } catch (Exception e) {
            Log.w(InterfoneService.TAG, "enviar resposta falhou", e);
            return false;
        }
    }

    private void enviarTexto(String rapida) {
        estado.setText("Enviando \"" + rapida + "\"…");
        new Thread(() -> {
            boolean ok = false;
            String pc = WakeService.prefs(this).getString("pc_url", "");
            try {
                HttpURLConnection c = (HttpURLConnection)
                        new URL(pc + "/api/interfone/resposta-texto").openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                c.setRequestProperty("Content-Type", "application/json");
                c.getOutputStream().write(("{\"de\":\"Echo\",\"texto\":\""
                        + rapida + "\"}").getBytes("UTF-8"));
                ok = c.getResponseCode() == 200;
                c.disconnect();
            } catch (Exception ignored) {}
            final boolean deu = ok;
            handler.post(() -> estado.setText(deu
                    ? "✅ \"" + rapida + "\" enviado."
                    : "PC desligado: não enviado."));
        }, "interfone-texto").start();
    }

    // ---------- util ----------

    private LinearLayout linha() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER);
        return l;
    }

    private Button botao(String rotulo, android.view.View.OnClickListener clique) {
        Button btn = new Button(this);
        btn.setText(rotulo);
        btn.setTextSize(26);
        btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setAllCaps(false);
        btn.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, 100);
        lp.setMargins(10, 10, 10, 10);
        btn.setLayoutParams(lp);
        btn.setPadding(36, 0, 36, 0);
        btn.setOnClickListener(clique);
        return btn;
    }

    private TextView textoView(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void pararTocador() {
        if (video != null && video.isPlaying()) video.stopPlayback();
        if (tocador != null) {
            try { tocador.stop(); } catch (Exception ignored) {}
            tocador.release();
            tocador = null;
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        pararTocador();
        if (gravador != null) {
            try { gravador.stop(); } catch (Exception ignored) {}
            gravador.release();
            gravador = null;
        }
        if (tts != null) { tts.stop(); tts.shutdown(); }
        // devolve o mic p/ a escuta do wake
        if (WakeService.ligado(this)) {
            startService(new Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_RETOMAR));
        }
        super.onDestroy();
    }
}
