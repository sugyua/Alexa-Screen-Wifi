package br.marcio.ultronlauncher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Tela cheia do aviso de sair: bipe local sempre, voz pelo PC quando
 * ele esta ligado (a ROM nao tem motor TTS). Sem PC, bipe + texto.
 */
public class SairDisparoActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ToneGenerator tom;
    private boolean resolvido = false;
    private int bipes = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Noturno.acordar(this, "sair", 15);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        String tipo = getIntent().getStringExtra("tipo");
        if (tipo == null) tipo = "sair";

        String titulo, frase;
        switch (tipo) {
            case "antes":
                titulo = "⏰ SAI EM 10 MINUTOS, MARCIO";
                frase = "Marcio, sai em dez minutos. Trajeto de uns "
                        + Sair.trajetoMin(this) + " minutos para "
                        + Sair.destino(this) + ".";
                break;
            case "teste":
                titulo = "⏰ TESTE — HORA DE SAIR";
                frase = "Teste do aviso de sair, Marcio. Funcionando.";
                break;
            default:
                titulo = "🚪 SAI AGORA, MARCIO";
                frase = "Sai agora, Marcio. Trajeto de uns "
                        + Sair.trajetoMin(this) + " minutos para "
                        + Sair.destino(this) + ".";
        }

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setGravity(Gravity.CENTER);
        raiz.setPadding(64, 40, 64, 40);

        TextView cab = new TextView(this);
        cab.setText(titulo);
        cab.setTextSize(64);
        cab.setTextColor(MainActivity.VERMELHO);
        cab.setTypeface(Typeface.DEFAULT_BOLD);
        cab.setGravity(Gravity.CENTER);
        raiz.addView(cab);

        TextView detalhe = new TextView(this);
        detalhe.setText("Destino: " + (Sair.destino(this).isEmpty()
                        ? "(teste)" : Sair.destino(this))
                + "\nTrajeto ~" + Math.max(0, Sair.trajetoMin(this)) + " min ("
                + Sair.rotuloMeio(Sair.meio(this)) + ") + margem "
                + Sair.margemMin(this) + " min — sem trânsito ao vivo");
        detalhe.setTextSize(30);
        detalhe.setTextColor(Color.WHITE);
        detalhe.setGravity(Gravity.CENTER);
        detalhe.setPadding(0, 30, 0, 40);
        raiz.addView(detalhe);

        Button ok = new Button(this);
        ok.setText("JÁ VOU");
        ok.setTextSize(32);
        ok.setTextColor(Color.WHITE);
        ok.setTypeface(Typeface.DEFAULT_BOLD);
        ok.setAllCaps(false);
        ok.setBackground(MainActivity.fundoBotao());
        ok.setLayoutParams(new LinearLayout.LayoutParams(460, 120));
        ok.setOnClickListener(v -> { resolvido = true; finish(); });
        raiz.addView(ok);
        setContentView(raiz);

        try {
            tom = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
        } catch (Exception e) {
            Log.w(Sair.TAG, "tom", e);
        }
        bipar();
        falarPeloPc(frase);
        Log.i(Sair.TAG, "tela de sair aberta tipo=" + tipo);
    }

    private void bipar() {
        if (resolvido || bipes > 12) return;
        bipes++;
        if (tom != null) tom.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700);
        handler.postDelayed(this::bipar, 3000);
    }

    private void falarPeloPc(String frase) {
        String pc = getSharedPreferences("ultron", MODE_PRIVATE)
                .getString("pc_url", "");
        if (pc.isEmpty()) {
            Log.i(Sair.TAG, "sem PC configurado: so bipe");
            return;
        }
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(pc + "/api/falar").openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(20000);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                String corpo = "{\"texto\":\"" + frase.replace("\"", "'") + "\"}";
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(corpo.getBytes("UTF-8"));
                }
                if (conn.getResponseCode() != 200) {
                    Log.i(Sair.TAG, "voz pelo PC indisponivel; so bipe");
                    return;
                }
                File tmp = new File(getCacheDir(), "sair-voz.wav");
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioStreamType(AudioManager.STREAM_ALARM);
                mp.setDataSource(tmp.getAbsolutePath());
                mp.setOnCompletionListener(MediaPlayer::release);
                mp.prepare();
                mp.start();
                Log.i(Sair.TAG, "voz pelo PC tocando: " + frase);
            } catch (Exception e) {
                Log.i(Sair.TAG, "PC desligado/sem voz; so bipe (" + e.getMessage() + ")");
            }
        }).start();
    }

    @Override protected void onDestroy() {
        resolvido = true;
        handler.removeCallbacksAndMessages(null);
        if (tom != null) tom.release();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        // aviso exige tocar JÁ VOU
    }
}
