package br.marcio.ultronlauncher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.VideoView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Rosto animado em tela cheia, 2 modelos p/ ele escolher:
 * A) rosto inteiro (testa/queixo visiveis) e B) so os olhos grandes.
 * Botao MODELO alterna e salva nas prefs. Toque volta; segurar
 * alterna o estado (demonstracao). Extras: estado, legenda, modelo.
 */
public class RostoActivity extends Activity {
    private static final String[] ESTADOS = {
            RostoView.REPOUSO, RostoView.OUVINDO, RostoView.PENSANDO,
            RostoView.FALANDO, RostoView.ERRO, RostoView.DORMINDO};
    private RostoView rosto;
    private Button botaoModelo;
    private int indice = 0;
    private VideoView loop;
    private final android.os.Handler vigia = new android.os.Handler();
    private final Runnable sincronizar = new Runnable() {
        @Override public void run() {
            boolean usar = RostoView.MODELO_CG.equals(rosto.getModelo())
                    && (RostoView.REPOUSO.equals(rosto.getEstado())
                    || RostoView.FALANDO.equals(rosto.getEstado()));
            if (usar && loop.getVisibility() != android.view.View.VISIBLE) {
                loop.setVisibility(android.view.View.VISIBLE);
                if (!loop.isPlaying()) loop.start();
            } else if (!usar && loop.getVisibility() == android.view.View.VISIBLE) {
                loop.pause();
                loop.setVisibility(android.view.View.GONE);
            }
            vigia.postDelayed(this, 400);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        rosto = new RostoView(this);
        aplicar(getIntent());
        rosto.setOnClickListener(v -> finish());
        rosto.setOnLongClickListener(v -> {
            indice = (indice + 1) % ESTADOS.length;
            rosto.setEstado(ESTADOS[indice]);
            Log.i("UltronRosto", "segurar -> " + ESTADOS[indice]);
            return true;
        });

        botaoModelo = new Button(this);
        botaoModelo.setTextSize(22);
        botaoModelo.setTextColor(Color.WHITE);
        botaoModelo.setTypeface(Typeface.DEFAULT_BOLD);
        botaoModelo.setAllCaps(false);
        botaoModelo.setBackground(MainActivity.fundoBotao());
        botaoModelo.setPadding(30, 0, 30, 0);
        botaoModelo.setOnClickListener(v -> {
            String[] ms = RostoView.MODELOS;
            int i = 0;
            for (int k = 0; k < ms.length; k++)
                if (ms[k].equals(rosto.getModelo())) i = k;
            rosto.setModelo(ms[(i + 1) % ms.length]);
            pintarBotao();
        });
        pintarBotao();

        FrameLayout moldura = new FrameLayout(this);
        moldura.setBackgroundColor(Color.BLACK);
        moldura.addView(rosto, new FrameLayout.LayoutParams(-1, -1));
        loop = new VideoView(this);
        loop.setVisibility(android.view.View.GONE);
        try {
            File destino = new File(getCacheDir(), "ultron-loop.mp4");
            if (!destino.exists() || destino.length() < 100000) {
                try (InputStream in = getAssets().open("rosto/ultron-loop.mp4");
                     FileOutputStream out = new FileOutputStream(destino)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
            }
            loop.setVideoPath(destino.getAbsolutePath());
            loop.setOnPreparedListener(mp -> {
                mp.setLooping(true); mp.setVolume(0f, 0f);
                Log.i("UltronRosto", "loop mp4 pronto");
            });
            loop.setOnErrorListener((mp, what, extra) -> {
                Log.w("UltronRosto", "loop mp4 erro " + what + "/" + extra);
                loop.setVisibility(android.view.View.GONE);
                return true;
            });
        } catch (Exception e) {
            Log.w("UltronRosto", "loop mp4 indisponivel: " + e.getMessage());
        }
        loop.setOnClickListener(v -> finish());
        moldura.addView(loop, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, 84);
        lp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        lp.setMargins(0, 0, 36, 28);
        moldura.addView(botaoModelo, lp);
        setContentView(moldura);
        Log.i("UltronRosto", "tela aberta estado=" + rosto.getEstado()
                + " modelo=" + rosto.getModelo());
    }

    private void pintarBotao() {
        String nome;
        switch (rosto.getModelo()) {
            case RostoView.MODELO_GM: nome = "GEMINI ROSTO"; break;
            case RostoView.MODELO_CG_OLHOS: nome = "CHATGPT OLHOS"; break;
            case RostoView.MODELO_GM_OLHOS: nome = "GEMINI OLHOS"; break;
            default: nome = "CHATGPT ROSTO";
        }
        botaoModelo.setText("MODELO: " + nome + " (toque p/ trocar)");
    }

    private void aplicar(android.content.Intent i) {
        if (i == null) return;
        String modelo = i.getStringExtra("modelo");
        if (modelo != null) rosto.setModelo(modelo);
        String inicial = i.getStringExtra("estado");
        if (inicial != null) {
            rosto.setEstado(inicial);
            for (int k = 0; k < ESTADOS.length; k++)
                if (ESTADOS[k].equals(rosto.getEstado())) indice = k;
        }
        String legenda = i.getStringExtra("legenda");
        if (legenda != null) rosto.setLegenda(legenda);
    }

    @Override protected void onResume() {
        super.onResume();
        vigia.removeCallbacks(sincronizar);
        vigia.post(sincronizar);
    }

    @Override protected void onPause() {
        vigia.removeCallbacks(sincronizar);
        if (loop != null && loop.isPlaying()) loop.pause();
        super.onPause();
    }

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        aplicar(i);
        pintarBotao();
    }
}
