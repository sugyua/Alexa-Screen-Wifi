package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;

/**
 * Item 21: tela CASA — ar LG via ThinQ Connect oficial.
 * QR grande (gerado localmente, asset) p/ ele escanear com o celular,
 * criar o token na LG e colar aqui uma vez. Lampadas Tuya vem depois.
 */
public class CasaActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView estado, resultado, tempAlvo, estadoQuarto, estadoBanheiro, estadoPc;
    private Button btnQuarto, btnBanheiro;
    private EditText campoToken;
    private CheckBox apagarToken;
    private boolean vivo = true;
    private int graus = 22;

    private SharedPreferences prefs() {
        return getSharedPreferences("ultron", MODE_PRIVATE);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);

        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(48, 20, 48, 20);
        raiz.addView(texto("🏠 CASA — Dispositivos", 40, MainActivity.VERMELHO, true));
        estado = texto("", 24, Color.WHITE, true);
        raiz.addView(estado);

        resultado = texto("", 22, MainActivity.CINZA, false);
        // ---- HUB: todos os dispositivos controlaveis (29/12) ----
        raiz.addView(texto("💡 Lâmpadas", 30, MainActivity.VERMELHO, true));
        estadoQuarto = texto("Luz do quarto: verificando…", 23, Color.WHITE, false);
        raiz.addView(estadoQuarto);
        LinearLayout lq = linha();
        btnQuarto = botao("💡 QUARTO — …");
        btnQuarto.setOnClickListener(v -> alternar("quarto", btnQuarto, estadoQuarto));
        lq.addView(btnQuarto);
        raiz.addView(lq);
        estadoBanheiro = texto("Luz do banheiro: verificando…", 23, Color.WHITE, false);
        raiz.addView(estadoBanheiro);
        LinearLayout lb = linha();
        btnBanheiro = botao("💡 BANHEIRO — …");
        btnBanheiro.setOnClickListener(v -> alternar("banheiro", btnBanheiro, estadoBanheiro));
        lb.addView(btnBanheiro);
        raiz.addView(lb);
        raiz.addView(texto(LampadasTuya.configurada(this, "cozinha")
                ? "Luz da cozinha: configurada (config em LÂMPADAS TUYA abaixo)"
                : "Luz da cozinha: pendente — não apareceu na conta Tuya vinculada",
                21, MainActivity.CINZA, false));

        raiz.addView(texto("🖥 PC", 30, MainActivity.VERMELHO, true));
        estadoPc = texto("PC: verificando…", 23, Color.WHITE, false);
        raiz.addView(estadoPc);
        LinearLayout lpc = linha();
        Button pcLiga = botao("LIGAR PC");
        pcLiga.setOnClickListener(v -> emRede(() -> PcControl.ligar(this)));
        lpc.addView(pcLiga);
        Button pcTela = botao("DESLIGAR / CONFIG PC");
        pcTela.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, PcActivity.class)));
        lpc.addView(pcTela);
        raiz.addView(lpc);

        raiz.addView(texto("📷 Presença · 🖵 Quarta tela · 🎵 Música · 🐱 Gatos",
                30, MainActivity.VERMELHO, true));
        LinearLayout loutros = linha();
        Button pres = botao(PresencaService.ligada(this)
                ? "PRESENÇA: LIGADA" : "PRESENÇA: desligada");
        pres.setOnClickListener(v -> {
            if (PresencaService.ligada(this))
                PresencaService.enviar(this, PresencaService.ACAO_DESLIGAR);
            else PresencaService.enviar(this, PresencaService.ACAO_LIGAR);
            handler.postDelayed(() -> { if (vivo) pres.setText(
                    PresencaService.ligada(this)
                    ? "PRESENÇA: LIGADA" : "PRESENÇA: desligada"); }, 800);
        });
        loutros.addView(pres);
        Button quarta = botao("QUARTA TELA");
        quarta.setOnClickListener(v -> {
            android.content.Intent i = getPackageManager()
                    .getLaunchIntentForPackage("ph.spacedesk.beta");
            if (i != null) startActivity(i);
            else resultado.setText("spacedesk não instalado.");
        });
        loutros.addView(quarta);
        Button musica = botao("SPOTIFY / MÚSICA");
        musica.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, MusicaActivity.class)));
        loutros.addView(musica);
        Button gatos = botao("CÂMERA GATOS");
        gatos.setOnClickListener(v -> {
            android.content.Intent i = new android.content.Intent(
                    this, PainelActivity.class);
            i.putExtra("aba", "camera");
            startActivity(i);
        });
        loutros.addView(gatos);
        raiz.addView(loutros);

        raiz.addView(texto("❄ Ar LG", 30, MainActivity.VERMELHO, true));

        // QR + passos lado a lado
        LinearLayout topo = new LinearLayout(this);
        topo.setOrientation(LinearLayout.HORIZONTAL);
        ImageView qr = new ImageView(this);
        try (InputStream in = getAssets().open("qr-lg.png")) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            qr.setImageBitmap(bmp);
        } catch (Exception e) {
            android.util.Log.i(ArLg.TAG, "qr asset falhou: " + e);
        }
        qr.setBackgroundColor(Color.WHITE);
        qr.setPadding(16, 16, 16, 16);
        topo.addView(qr, new LinearLayout.LayoutParams(430, 430));
        LinearLayout passos = new LinearLayout(this);
        passos.setOrientation(LinearLayout.VERTICAL);
        passos.setPadding(36, 0, 0, 0);
        passos.addView(texto(
                "1. Escaneia o QR com o celular\n"
                + "   (connect-pat.lgthinq.com)\n"
                + "2. Loga com a conta LG do app ThinQ\n"
                + "   (conta LG nativa; login Google/\n"
                + "   Facebook pode nao gerar token)\n"
                + "3. ADD NEW TOKEN, nome \"Ultron\",\n"
                + "   marca TODOS os escopos\n"
                + "4. CREATE TOKEN e copia o token\n"
                + "   (comeca com thinqpat_)\n"
                + "5. Cola o token aqui embaixo e\n"
                + "   toca SALVAR + TESTAR",
                25, Color.WHITE, false));
        topo.addView(passos);
        raiz.addView(topo);

        boolean tem = ArLg.temToken(this);
        campoToken = new EditText(this);
        campoToken.setHint(tem
                ? "Token LG configurado (vazio = manter)"
                : "Token LG (cole aqui uma vez)");
        campoToken.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        campoToken.setTextColor(Color.WHITE);
        campoToken.setHintTextColor(MainActivity.CINZA);
        campoToken.setTextSize(22);
        raiz.addView(campoToken);
        apagarToken = new CheckBox(this);
        apagarToken.setText("Apagar o token LG desta Echo");
        apagarToken.setTextColor(Color.WHITE);
        apagarToken.setTextSize(20);
        apagarToken.setVisibility(tem ? CheckBox.VISIBLE : CheckBox.GONE);
        raiz.addView(apagarToken);

        LinearLayout linha1 = linha();
        Button salvar = botao("SALVAR TOKEN");
        salvar.setOnClickListener(v -> salvar());
        linha1.addView(salvar);
        Button testar = botao("TESTAR CONEXÃO");
        testar.setOnClickListener(v -> emRede(() -> ArLg.testarEListar(this)));
        linha1.addView(testar);
        Button verEstado = botao("VER ESTADO");
        verEstado.setOnClickListener(v -> emRede(() -> ArLg.estado(this)));
        linha1.addView(verEstado);
        raiz.addView(linha1);

        LinearLayout linha2 = linha();
        Button ligar = botao("LIGAR AR");
        ligar.setOnClickListener(v -> emRede(() -> ArLg.ligar(this)));
        linha2.addView(ligar);
        Button desligar = botao("DESLIGAR AR");
        desligar.setOnClickListener(v -> emRede(() -> ArLg.desligar(this)));
        linha2.addView(desligar);
        Button menos = botao("−");
        menos.setOnClickListener(v -> { graus = Math.max(16, graus - 1);
                tempAlvo.setText(graus + "°C"); });
        linha2.addView(menos);
        tempAlvo = texto(graus + "°C", 30, Color.WHITE, true);
        tempAlvo.setGravity(Gravity.CENTER);
        linha2.addView(tempAlvo, new LinearLayout.LayoutParams(150, 92));
        Button mais = botao("+");
        mais.setOnClickListener(v -> { graus = Math.min(30, graus + 1);
                tempAlvo.setText(graus + "°C"); });
        linha2.addView(mais);
        Button aplicar = botao("APLICAR °C");
        aplicar.setOnClickListener(v ->
                emRede(() -> ArLg.temperatura(this, graus)));
        linha2.addView(aplicar);
        raiz.addView(linha2);

        LinearLayout linha3 = linha();
        String[][] modos = {{"FRIO", "COOL"}, {"SECO", "AIR_DRY"},
                {"VENTILADOR", "FAN"}, {"AUTO", "AUTO"},
                {"QUENTE", "HEAT"}};
        for (String[] par : modos) {
            Button btn = botao(par[0]);
            btn.setOnClickListener(v -> emRede(() -> ArLg.modo(this, par[1])));
            linha3.addView(btn);
        }
        raiz.addView(linha3);

        raiz.addView(resultado);
        LinearLayout linhaLamp = linha();
        Button lampadas = botao("💡 LÂMPADAS TUYA");
        lampadas.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, LampadasActivity.class)));
        linhaLamp.addView(lampadas);
        raiz.addView(linhaLamp);
        raiz.addView(texto("Voz: \"liga o ar\", \"desliga o ar\", "
                + "\"ar em 22 graus\", \"apaga a luz do quarto\".",
                20, MainActivity.CINZA, false));

        LinearLayout rodape = linha();
        Button voltar = botao("< INICIO");
        voltar.setOnClickListener(v -> finish());
        rodape.addView(voltar);
        raiz.addView(rodape);

        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(raiz);
        setContentView(rolagem);
        atualizarEstado();
    }

    @Override protected void onDestroy() {
        vivo = false;
        super.onDestroy();
    }

    private void salvar() {
        SharedPreferences.Editor ed = prefs().edit();
        String token = campoToken.getText().toString().trim();
        if (apagarToken.isChecked()) {
            ed.remove("lg_token").remove("lg_device_id")
                    .remove("lg_aparelho_nome");
            resultado.setText("Token apagado.");
        } else if (!token.isEmpty()) {
            ed.putString("lg_token", token);
            resultado.setText("Token salvo. Tocando TESTAR sozinho…");
            ed.apply();
            emRede(() -> ArLg.testarEListar(this));
            atualizarEstado();
            return;
        } else {
            resultado.setText("Nada pra salvar (campo vazio).");
        }
        ed.apply();
        atualizarEstado();
    }

    private interface Acao { String run(); }

    private void emRede(Acao acao) {
        resultado.setText("…");
        new Thread(() -> {
            String r = acao.run();
            handler.post(() -> {
                if (!vivo) return;
                resultado.setText(r);
                atualizarEstado();
            });
        }).start();
    }

    private void rotulo(Button btn, String comodo, Boolean ligada) {
        btn.setText("💡 " + comodo.toUpperCase() + " — "
                + (ligada == null ? "?" : ligada ? "ON" : "OFF"));
    }

    private void alternar(String comodo, Button btn, TextView alvo) {
        btn.setText("💡 " + comodo.toUpperCase() + " — …");
        new Thread(() -> {
            Boolean atual = LampadasTuya.estadoLigada(this, comodo);
            boolean destino = atual == null || !atual;
            LampadasTuya.ligar(this, comodo, destino);
            try { Thread.sleep(700); } catch (Exception ignored) {}
            Boolean novo = LampadasTuya.estadoLigada(this, comodo);
            String r = LampadasTuya.estado(this, comodo);
            handler.post(() -> {
                if (!vivo) return;
                rotulo(btn, comodo, novo != null ? novo : destino);
                alvo.setText(r);
            });
        }).start();
    }

    private void atualizarHub() {
        new Thread(() -> {
            String q = LampadasTuya.estado(this, "quarto");
            String b = LampadasTuya.estado(this, "banheiro");
            Boolean lq2 = LampadasTuya.estadoLigada(this, "quarto");
            Boolean lb2 = LampadasTuya.estadoLigada(this, "banheiro");
            boolean pc = PcControl.pcLigado(this);
            handler.post(() -> {
                if (!vivo) return;
                estadoQuarto.setText(q);
                estadoBanheiro.setText(b);
                rotulo(btnQuarto, "quarto", lq2);
                rotulo(btnBanheiro, "banheiro", lb2);
                estadoPc.setText(pc ? "PC: LIGADO" : "PC: desligado/sem resposta");
            });
        }).start();
    }

    private void atualizarEstado() {
        atualizarHub();
        if (!ArLg.temToken(this)) {
            estado.setText("Ar LG: sem token ainda — escaneia o QR");
            estado.setTextColor(MainActivity.VERMELHO);
            return;
        }
        estado.setText("Ar LG: token configurado"
                + (ArLg.aparelhoNome(this).isEmpty() ? ""
                   : " (" + ArLg.aparelhoNome(this) + ")")
                + " — verificando…");
        estado.setTextColor(Color.parseColor("#3DDC84"));
        new Thread(() -> {
            String r = ArLg.estado(this);
            handler.post(() -> { if (vivo) estado.setText(r); });
        }).start();
    }

    private TextView texto(String t, int tam, int cor, boolean negrito) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(tam);
        v.setTextColor(cor);
        if (negrito) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, 6, 0, 6);
        return v;
    }

    private LinearLayout linha() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, 8, 0, 8);
        return l;
    }

    private Button botao(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextColor(Color.WHITE);
        b.setTextSize(23);
        b.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, 92, 1f);
        lp.setMargins(8, 0, 8, 0);
        b.setLayoutParams(lp);
        return b;
    }
}
