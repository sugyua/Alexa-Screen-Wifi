package br.marcio.ultronlauncher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Item 26 - Tela de repouso contextual. Toque, presenca nova ou wake
 * (WakeService abre OuvindoActivity por cima) encerra. Sem controles de
 * musica aqui: so capa/hora. Sem anti burn-in perceptivel.
 */
public class ScreensaverActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView relogio, linha;
    private ImageView capa;
    private RostoView rosto;
    private long entrouMs;
    private boolean vivo = true;
    private String chaveCapa = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);
        Screensaver.ativo = true;
        entrouMs = System.currentTimeMillis();

        FrameLayout moldura = new FrameLayout(this);
        moldura.setBackgroundColor(Color.BLACK);
        LinearLayout centro = new LinearLayout(this);
        centro.setOrientation(LinearLayout.VERTICAL);
        centro.setGravity(Gravity.CENTER_HORIZONTAL);
        centro.setPadding(48, 32, 48, 32);
        rosto = new RostoView(this);
        rosto.setEstado(RostoView.REPOUSO);
        centro.addView(rosto, new LinearLayout.LayoutParams(760, 380));
        capa = new ImageView(this);
        capa.setScaleType(ImageView.ScaleType.CENTER_CROP);
        capa.setVisibility(android.view.View.GONE);
        centro.addView(capa, new LinearLayout.LayoutParams(380, 380));
        relogio = texto("--:--", 110, Color.WHITE, true);
        relogio.setGravity(Gravity.CENTER);
        centro.addView(relogio);
        linha = texto("", 30, MainActivity.CINZA, false);
        linha.setGravity(Gravity.CENTER);
        centro.addView(linha);
        moldura.addView(centro, new FrameLayout.LayoutParams(-1, -1));
        setContentView(moldura);
        Clima5.atualizarSeVelho(this);
        tique();
    }

    private TextView texto(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void tique() {
        if (!vivo) return;
        // sai sozinho se o contexto mandar: noturno/quarta tela vencem
        if (Brilho.quartaTelaAtiva || Noturno.ativo) { sair(); return; }
        if (PresencaService.ligada(this)
                && PresencaService.ultimaPresencaMs > entrouMs + 3000) {
            sair(); return;
        }
        int hora = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        Screensaver.Entrada e = new Screensaver.Entrada();
        e.noite = hora >= 23 || hora < 6;
        e.musicaTocando = MidiaListener.tocando
                && !MidiaListener.titulo.isEmpty();
        e.alertaChuva = !Clima5.alertaCache(this).isEmpty();
        Screensaver.Conteudo conteudo = Screensaver.conteudo(e);

        relogio.setText(new SimpleDateFormat("HH:mm", Locale.ROOT)
                .format(new Date()));
        boolean musica = conteudo == Screensaver.Conteudo.MUSICA;
        capa.setVisibility(musica ? android.view.View.VISIBLE
                : android.view.View.GONE);
        rosto.setVisibility(musica
                || conteudo == Screensaver.Conteudo.RELOGIO_MINIMO
                ? android.view.View.GONE : android.view.View.VISIBLE);
        relogio.setTextColor(conteudo == Screensaver.Conteudo.RELOGIO_MINIMO
                ? Color.parseColor("#5A0A08") : Color.WHITE);
        if (musica) {
            String chave = MidiaListener.pacote + "|" + MidiaListener.titulo;
            if (!chave.equals(chaveCapa)) {
                chaveCapa = chave;
                if (MidiaListener.capa != null)
                    capa.setImageBitmap(MidiaListener.capa);
            }
            linha.setText(MidiaListener.titulo + " — " + MidiaListener.artista);
        } else if (conteudo == Screensaver.Conteudo.CLIMA) {
            linha.setText(Clima5.alertaCache(this));
        } else if (conteudo == Screensaver.Conteudo.RELOGIO_MINIMO) {
            linha.setText("");
        } else {
            String alerta = Clima5.alertaCache(this);
            linha.setText(new SimpleDateFormat("EEEE, d 'de' MMMM",
                    new Locale("pt", "BR")).format(new Date())
                    + (alerta.isEmpty() ? "" : "\n" + alerta));
        }
        handler.postDelayed(this::tique, 5000);
    }

    private void sair() {
        Screensaver.registrarAtividade();
        finish();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) sair();
        return true;
    }

    @Override protected void onDestroy() {
        vivo = false;
        Screensaver.ativo = false;
        super.onDestroy();
    }
}
