package br.marcio.ultronlauncher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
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

import java.util.Locale;

/** Tela cheia do aviso disparado: som, voz grave, adiar/dispensar. */
public class AvisoDisparoActivity extends Activity implements TextToSpeech.OnInitListener {
    private TextToSpeech tts;
    private ToneGenerator tom;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long id;
    private String texto = "";
    private boolean resolvido = false;
    private int repeticoes = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Noturno.acordar(this, "aviso", 15);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        id = getIntent().getLongExtra("id", -1);
        texto = getIntent().getStringExtra("texto");
        if (texto == null) texto = "Aviso";

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setGravity(Gravity.CENTER);
        raiz.setPadding(64, 40, 64, 40);

        TextView cab = new TextView(this);
        cab.setText("⏰ AVISO");
        cab.setTextSize(34); cab.setTextColor(MainActivity.VERMELHO);
        cab.setTypeface(Typeface.DEFAULT_BOLD); cab.setGravity(Gravity.CENTER);
        raiz.addView(cab);

        TextView corpo = new TextView(this);
        corpo.setText(texto);
        corpo.setTextSize(64); corpo.setTextColor(Color.WHITE);
        corpo.setTypeface(Typeface.DEFAULT_BOLD); corpo.setGravity(Gravity.CENTER);
        corpo.setPadding(0, 30, 0, 40);
        raiz.addView(corpo);

        LinearLayout linha = new LinearLayout(this);
        linha.setGravity(Gravity.CENTER);
        linha.addView(botao("ADIAR 5 MIN", v -> {
            resolvido = true;
            Avisos.concluir(this, id);
            Avisos.criar(this, texto, System.currentTimeMillis() + 5 * 60 * 1000L, "lembrete", 0);
            finish();
        }));
        linha.addView(botao("DISPENSAR", v -> {
            resolvido = true;
            Avisos.concluir(this, id);
            finish();
        }));
        raiz.addView(linha);
        setContentView(raiz);

        tts = new TextToSpeech(this, this);
        try {
            tom = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
        } catch (Exception e) { Log.w(Avisos.TAG, "tom", e); }
        bipar();
        Log.i(Avisos.TAG, "tela de disparo aberta: " + texto);
    }

    private Button botao(String rotulo, android.view.View.OnClickListener clique) {
        Button btn = new Button(this);
        btn.setText(rotulo); btn.setTextSize(30); btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD); btn.setAllCaps(false);
        btn.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(420, 110);
        lp.setMargins(16, 0, 16, 0);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(clique);
        return btn;
    }

    private void bipar() {
        if (resolvido || repeticoes > 20) return;
        if (tom != null) tom.startTone(ToneGenerator.TONE_PROP_BEEP, 400);
        handler.postDelayed(this::bipar, 2500);
    }

    @Override public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) {
            Log.w(Avisos.TAG, "TTS falhou status=" + status);
            return;
        }
        int r = tts.setLanguage(new Locale("pt", "BR"));
        Log.i(Avisos.TAG, "TTS pt-BR resultado=" + r);
        tts.setPitch(0.55f);
        tts.setSpeechRate(0.95f);
        falar();
    }

    private void falar() {
        if (resolvido || repeticoes > 6) return;
        repeticoes++;
        tts.speak("Marcio. " + texto, TextToSpeech.QUEUE_FLUSH, null, "aviso");
        handler.postDelayed(this::falar, 12000);
    }

    @Override protected void onDestroy() {
        resolvido = true;
        handler.removeCallbacksAndMessages(null);
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (tom != null) tom.release();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        // aviso exige adiar ou dispensar
    }
}
