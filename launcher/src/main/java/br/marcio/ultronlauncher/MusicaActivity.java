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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Locale;

/**
 * Tela de musica gigante: capa, nome/artista/album, progresso e
 * controles (aqui sim; na inicial a capa segue sem controles).
 * Somente Spotify/midia (radio removida a pedido do Marcio em 29/12/2026).
 */
public class MusicaActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ImageView capa;
    private TextView titulo, artista, album, tempos;
    private ProgressBar progresso;
    private Button btnPlay;
    private String chaveCapa = "";
    private ImageView fundoCapa; // item 44

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.HORIZONTAL);
        raiz.setBackgroundColor(Color.TRANSPARENT); // item 44: fundo atras
        raiz.setPadding(36, 24, 36, 20);
        // item 44: capa desfocada de fundo (atras de tudo, sem controles novos na inicial)
        fundoCapa = new ImageView(this);
        fundoCapa.setScaleType(ImageView.ScaleType.CENTER_CROP);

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
        linha2.addView(botao("INÍCIO", v -> finish()), peso(58));
        direita.addView(linha2);
        // item 44: fila/curtidas/curtir 1 toque (so nesta tela)
        LinearLayout linha3 = new LinearLayout(this);
        linha3.setOrientation(LinearLayout.HORIZONTAL);
        linha3.addView(botao("♥ Curtir", v -> {
            if (!SpotifyCapa.curtirAtual()) SpotifyCapa.abrirCurtidas(this);
        }), peso(58));
        linha3.addView(botao("Curtidas", v -> SpotifyCapa.abrirCurtidas(this)), peso(58));
        linha3.addView(botao("Fila", v -> SpotifyCapa.abrirFila(this)), peso(58));
        direita.addView(linha3);

        raiz.addView(direita, new LinearLayout.LayoutParams(0, -1, 1f));
        android.widget.FrameLayout moldura = new android.widget.FrameLayout(this);
        moldura.setBackgroundColor(Color.BLACK);
        moldura.addView(fundoCapa, new android.widget.FrameLayout.LayoutParams(-1, -1));
        moldura.addView(raiz, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(moldura);

        tique();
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
        MidiaListener.playPause();
    }

    private void volume(int delta) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                delta > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI);
    }

    private void abrirSpotify() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.spotify.music");
        if (i != null) startActivity(i);
    }

    private static String mmss(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60);
    }

    private void tique() {
        if (MidiaListener.controle != null && !MidiaListener.titulo.isEmpty()) {
            titulo.setText(MidiaListener.titulo);
            artista.setText(MidiaListener.artista);
            album.setText(MidiaListener.album);
            long pos = MidiaListener.posicaoMs();
            long dur = MidiaListener.duracaoMs;
            tempos.setText(dur > 0 ? mmss(pos) + " / " + mmss(dur) : mmss(pos));
            progresso.setProgress(dur > 0 ? (int) (1000 * pos / dur) : 0);
            String chave = MidiaListener.pacote + "|" + MidiaListener.titulo + "|" + (MidiaListener.capa != null);
            if (!chave.equals(chaveCapa)) {
                chaveCapa = chave;
                if (MidiaListener.capaOuLogo() != null) {
                    capa.setImageBitmap(MidiaListener.capaOuLogo());
                    android.graphics.Bitmap fundo =
                            SpotifyCapa.fundoDesfocado(MidiaListener.capa);
                    if (fundo != null) fundoCapa.setImageBitmap(fundo);
                } else capa.setImageResource(android.R.drawable.ic_media_play);
                android.util.Log.i("UltronMusica", "capa/info: '" + MidiaListener.titulo
                        + "' - " + MidiaListener.artista + " album='" + MidiaListener.album
                        + "' dur=" + dur + " capa=" + (MidiaListener.capa != null));
            }
        } else {
            titulo.setText("Nada tocando");
            artista.setText("Abra o Spotify para tocar");
            album.setText("");
            tempos.setText("");
            progresso.setProgress(0);
            if (!"vazio".equals(chaveCapa)) {
                chaveCapa = "vazio";
                capa.setImageResource(android.R.drawable.ic_media_play);
            }
        }
        btnPlay.setText(MidiaListener.tocando ? "⏸" : "▶");
        handler.postDelayed(this::tique, 500);
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.imersivo(this);
    }
}
