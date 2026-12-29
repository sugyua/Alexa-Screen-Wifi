package br.marcio.alexascreen;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Alexa Screen Wi-Fi — cliente MJPEG para a Echo Show 8 (1280x800).
 * Mostra em tela cheia o stream do emissor no PC, reconecta sozinho,
 * mantém a tela ligada e manda o toque de volta como clique.
 * Toque longo = trocar o endereço do PC.
 */
public class MainActivity extends Activity {
    private static final String PREFS = "alexa-screen";
    private static final String CHAVE_ENDERECO = "endereco"; // ex.: 192.168.0.10:8791

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService rede = Executors.newCachedThreadPool();
    private volatile boolean rodando = false;
    private volatile String endereco = "";

    private FrameLayout raiz;
    private ImageView tela;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        esconderBarras();

        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);

        tela = new ImageView(this);
        tela.setScaleType(ImageView.ScaleType.FIT_CENTER);
        raiz.addView(tela, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(Color.rgb(255, 80, 80));
        status.setTextSize(22);
        status.setGravity(Gravity.CENTER);
        status.setPadding(24, 24, 24, 24);
        raiz.addView(status, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        setContentView(raiz);
        configurarToque();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        endereco = prefs.getString(CHAVE_ENDERECO, "");
        if (endereco.isEmpty()) {
            mostrarConfiguracao();
        } else {
            iniciarStream();
        }
    }

    private void esconderBarras() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) esconderBarras();
    }

    // ---------- configuração do endereço ----------

    private void mostrarConfiguracao() {
        rodando = false;
        LinearLayout caixa = new LinearLayout(this);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.setGravity(Gravity.CENTER);
        caixa.setPadding(80, 40, 80, 40);
        caixa.setBackgroundColor(Color.BLACK);

        TextView titulo = new TextView(this);
        titulo.setText("ALEXA SCREEN — endereço do PC");
        titulo.setTextColor(Color.WHITE);
        titulo.setTextSize(30);
        titulo.setGravity(Gravity.CENTER);
        caixa.addView(titulo);

        TextView ajuda = new TextView(this);
        ajuda.setText("Rode o emissor no PC (iniciar-emissor.cmd) e digite o endereço que ele mostrar.\nEx.: 192.168.0.10:8791");
        ajuda.setTextColor(Color.rgb(180, 180, 180));
        ajuda.setTextSize(18);
        ajuda.setGravity(Gravity.CENTER);
        ajuda.setPadding(0, 16, 0, 24);
        caixa.addView(ajuda);

        EditText campo = new EditText(this);
        campo.setText(endereco);
        campo.setHint("192.168.0.10:8791");
        campo.setTextColor(Color.WHITE);
        campo.setHintTextColor(Color.GRAY);
        campo.setTextSize(26);
        campo.setGravity(Gravity.CENTER);
        caixa.addView(campo);

        Button conectar = new Button(this);
        conectar.setText("CONECTAR");
        conectar.setTextSize(24);
        conectar.setOnClickListener(v -> {
            String valor = campo.getText().toString().trim()
                    .replace("http://", "").replace("https://", "")
                    .replace("/stream.mjpg", "");
            if (!valor.contains(":")) valor = valor + ":8791";
            endereco = valor;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString(CHAVE_ENDERECO, endereco).apply();
            setContentView(raiz);
            esconderBarras();
            iniciarStream();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = 24;
        caixa.addView(conectar, lp);

        setContentView(caixa);
    }

    // ---------- stream MJPEG ----------

    private void iniciarStream() {
        rodando = true;
        mostrarStatus("Conectando em " + endereco + " …\n(toque longo troca o endereço)");
        rede.execute(this::lacoStream);
    }

    private void lacoStream() {
        while (rodando) {
            try {
                URL url = new URL("http://" + endereco + "/stream.mjpg");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Accept", "multipart/x-mixed-replace");
                try (InputStream in = new BufferedInputStream(conn.getInputStream(), 65536)) {
                    lerFrames(in);
                }
            } catch (Exception e) {
                if (rodando) {
                    mostrarStatus("Sem conexão com " + endereco
                            + "\nPC/emissor ligado? Mesmo Wi-Fi? Tentando de novo…"
                            + "\n(toque longo troca o endereço)");
                }
            }
            dormir(2000); // reconecta sozinho
        }
    }

    /** Lê frames JPEG de um multipart/x-mixed-replace (boundary livre). */
    private void lerFrames(InputStream in) throws Exception {
        ByteArrayOutputStream atual = new ByteArrayOutputStream(131072);
        int anterior = -1;
        boolean dentro = false;
        boolean primeiro = true;
        int b;
        while (rodando && (b = in.read()) != -1) {
            if (!dentro) {
                // procura o início do JPEG: FF D8
                if (anterior == 0xFF && b == 0xD8) {
                    dentro = true;
                    atual.reset();
                    atual.write(0xFF);
                    atual.write(0xD8);
                }
            } else {
                atual.write(b);
                if (anterior == 0xFF && b == 0xD9) { // fim do JPEG
                    byte[] jpeg = atual.toByteArray();
                    Bitmap bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                    if (bmp != null) {
                        if (primeiro) {
                            primeiro = false;
                            ui.post(() -> status.setVisibility(View.GONE));
                        }
                        ui.post(() -> tela.setImageBitmap(bmp));
                    }
                    dentro = false;
                }
            }
            anterior = b;
        }
    }

    // ---------- toque vira clique ----------

    private void configurarToque() {
        final long[] inicio = {0};
        tela.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                inicio[0] = System.currentTimeMillis();
                return true;
            }
            if (ev.getAction() == MotionEvent.ACTION_UP) {
                long duracao = System.currentTimeMillis() - inicio[0];
                if (duracao > 800) {
                    mostrarConfiguracao();
                } else if (v.getWidth() > 0 && v.getHeight() > 0) {
                    float xRel = ev.getX() / v.getWidth();
                    float yRel = ev.getY() / v.getHeight();
                    enviarClique(xRel, yRel);
                }
                return true;
            }
            return false;
        });
    }

    private void enviarClique(float xRel, float yRel) {
        if (endereco.isEmpty()) return;
        rede.execute(() -> {
            try {
                URL url = new URL("http://" + endereco + "/clique");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(3000);
                conn.setReadTimeout(3000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                String corpo = "{\"x\":" + xRel + ",\"y\":" + yRel + "}";
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(corpo.getBytes(StandardCharsets.UTF_8));
                }
                conn.getResponseCode();
                conn.disconnect();
            } catch (Exception ignorado) {
                // clique perdido não derruba o stream
            }
        });
    }

    private void mostrarStatus(String texto) {
        ui.post(() -> {
            status.setText(texto);
            status.setVisibility(View.VISIBLE);
        });
    }

    private void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    protected void onDestroy() {
        rodando = false;
        rede.shutdownNow();
        super.onDestroy();
    }
}
