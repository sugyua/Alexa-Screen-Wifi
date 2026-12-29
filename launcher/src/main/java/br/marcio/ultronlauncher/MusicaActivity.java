package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Locale;

/**
 * Tela de musica gigante: capa, nome/artista/album, progresso e
 * controles (aqui sim; na inicial a capa segue sem controles).
 * Abaixo, radios web brasileiras sem conta.
 */
public class MusicaActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ImageView capa;
    private TextView titulo, artista, album, tempos, estadoRadio;
    private ProgressBar progresso;
    private Button btnPlay;
    private String chaveCapa = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.HORIZONTAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(36, 24, 36, 20);

        // esquerda: capa gigante
        LinearLayout esquerda = new LinearLayout(this);
        esquerda.setOrientation(LinearLayout.VERTICAL);
        esquerda.setGravity(Gravity.CENTER_HORIZONTAL);
        capa = new ImageView(this);
        capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
        capa.setBackground(MainActivity.fundoBotao());
        esquerda.addView(capa, new LinearLayout.LayoutParams(500, 500));
        tempos = texto("", 20, MainActivity.CINZA, false);
        tempos.setGravity(Gravity.CENTER);
        esquerda.addView(tempos);
        progresso = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progresso.setMax(1000);
        esquerda.addView(progresso, new LinearLayout.LayoutParams(540, 18));
        raiz.addView(esquerda, new LinearLayout.LayoutParams(580, -1));

        // direita: info + controles + radios
        LinearLayout direita = new LinearLayout(this);
        direita.setOrientation(LinearLayout.VERTICAL);
        direita.setPadding(28, 0, 0, 0);
        titulo = texto("Nada tocando", 40, Color.WHITE, true);
        titulo.setMaxLines(2);
        direita.addView(titulo);
        artista = texto("", 28, MainActivity.CINZA, false);
        direita.addView(artista);
        album = texto("", 22, MainActivity.CINZA, false);
        direita.addView(album);

        LinearLayout controles = new LinearLayout(this);
        controles.setOrientation(LinearLayout.HORIZONTAL);
        controles.setPadding(0, 14, 0, 6);
        controles.addView(botao("⏮", v -> MidiaListener.anterior()), peso(76));
        btnPlay = botao("⏯", v -> alternarPlay());
        controles.addView(btnPlay, peso(76));
        controles.addView(botao("⏭", v -> MidiaListener.proxima()), peso(76));
        controles.addView(botao("Vol −", v -> volume(-1)), peso(76));
        controles.addView(botao("Vol +", v -> volume(1)), peso(76));
        direita.addView(controles);

        LinearLayout linha2 = new LinearLayout(this);
        linha2.setOrientation(LinearLayout.HORIZONTAL);
        linha2.addView(botao("Spotify", v -> abrirSpotify()), peso(58));
        linha2.addView(botao("Parar rádio", v -> Radio.parar("botao")), peso(58));
        linha2.addView(botao("INÍCIO", v -> finish()), peso(58));
        direita.addView(linha2);

        estadoRadio = texto("", 20, MainActivity.VERMELHO, true);
        estadoRadio.setPadding(0, 10, 0, 4);
        direita.addView(estadoRadio);

        GridLayout grade = new GridLayout(this);
        grade.setColumnCount(2);
        for (String[] est : Radio.ESTACOES) {
            Button btn = botao(est[0], v -> Radio.tocar(this, est[0], est[1]));
            btn.setTextSize(16);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = 44;
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            lp.setMargins(5, 5, 5, 5);
            btn.setLayoutParams(lp);
            grade.addView(btn);
        }
        direita.addView(grade);
        raiz.addView(direita, new LinearLayout.LayoutParams(0, -1, 1f));
        setContentView(raiz);

        aplicarTeste(getIntent());
        tique();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        aplicarTeste(i);
    }

    // teste automatizado: --es radio "<nome exato>" ou "0".."9"; --es radio parar
    private void aplicarTeste(Intent intent) {
        String teste = intent != null ? intent.getStringExtra("radio") : null;
        if (teste == null || teste.isEmpty()) return;
        if ("parar".equals(teste)) { Radio.parar("teste"); return; }
        for (int i = 0; i < Radio.ESTACOES.length; i++) {
            if (teste.equals(Radio.ESTACOES[i][0]) || teste.equals(String.valueOf(i))) {
                Radio.tocar(this, Radio.ESTACOES[i][0], Radio.ESTACOES[i][1]);
                break;
            }
        }
    }

    private LinearLayout.LayoutParams peso(int altura) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, altura, 1f);
        lp.setMargins(5, 5, 5, 5);
        return lp;
    }

    private Button botao(String rotulo, View.OnClickListener clique) {
        Button btn = new Button(this);
        btn.setText(rotulo);
        btn.setTextSize(22);
        btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(MainActivity.fundoBotao());
        btn.setAllCaps(false);
        btn.setPadding(0, 0, 0, 0);
        btn.setOnClickListener(clique);
        return btn;
    }

    private TextView texto(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void alternarPlay() {
        if (Radio.tocando()) { Radio.parar("play/pause"); return; }
        MidiaListener.playPause();
    }

    private void volume(int delta) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                delta > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI);
    }

    private void abrirSpotify() {
        Radio.parar("abrir Spotify");
        Intent i = getPackageManager().getLaunchIntentForPackage("com.spotify.music");
        if (i != null) startActivity(i);
    }

    private static String mmss(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60);
    }

    private void tique() {
        boolean radio = Radio.tocando();
        if (radio) {
            titulo.setText(Radio.estacao);
            artista.setText("Rádio ao vivo");
            album.setText("");
            tempos.setText("conectando".equals(Radio.estado) ? "conectando…" : "ao vivo");
            progresso.setProgress(0);
            if (!"radio".equals(chaveCapa)) {
                chaveCapa = "radio";
                capa.setImageResource(android.R.drawable.ic_media_play);
            }
        } else if (MidiaListener.controle != null && !MidiaListener.titulo.isEmpty()) {
            titulo.setText(MidiaListener.titulo);
            artista.setText(MidiaListener.artista);
            album.setText(MidiaListener.album);
            long pos = MidiaListener.posicaoMs();
            long dur = MidiaListener.duracaoMs;
            tempos.setText(dur > 0 ? mmss(pos) + " / " + mmss(dur) : mmss(pos));
            progresso.setProgress(dur > 0 ? (int) (1000 * pos / dur) : 0);
            String chave = MidiaListener.pacote + "|" + MidiaListener.titulo;
            if (!chave.equals(chaveCapa)) {
                chaveCapa = chave;
                if (MidiaListener.capa != null) capa.setImageBitmap(MidiaListener.capa);
                else capa.setImageResource(android.R.drawable.ic_media_play);
                android.util.Log.i("UltronMusica", "capa/info: '" + MidiaListener.titulo
                        + "' - " + MidiaListener.artista + " album='" + MidiaListener.album
                        + "' dur=" + dur + " capa=" + (MidiaListener.capa != null));
            }
        } else {
            titulo.setText("Nada tocando");
            artista.setText("Abra o Spotify ou toque numa rádio abaixo");
            album.setText("");
            tempos.setText("");
            progresso.setProgress(0);
            if (!"vazio".equals(chaveCapa)) {
                chaveCapa = "vazio";
                capa.setImageResource(android.R.drawable.ic_media_play);
            }
        }
        btnPlay.setText((radio || MidiaListener.tocando) ? "⏸" : "▶");
        estadoRadio.setText(Radio.tocando()
                ? "📻 " + Radio.estado + ": " + Radio.estacao
                : ("erro".equals(Radio.estado)
                        ? "Rádio falhou (" + Radio.erro + ") — tente outra"
                        : "Rádios (sem conta):"));
        handler.postDelayed(this::tique, 500);
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.imersivo(this);
    }
}
