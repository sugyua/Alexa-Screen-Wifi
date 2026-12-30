package br.marcio.ultronlauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Item 17: tela do PC — estado, LIGAR (Wake-on-LAN), DESLIGAR
 * (confirmacao + token), e a configuracao que ja existia no dialogo
 * (endereco do servidor, PC ouve junto, chave Gemini).
 */
public class PcActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView estado, resultado;
    private EditText campoUrl, campoMac, campoToken, campoChave;
    private CheckBox pcOuve, apagarChave;
    private boolean vivo = true;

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
        raiz.setPadding(56, 24, 56, 20);

        raiz.addView(texto("🖥 PC", 40, MainActivity.VERMELHO, true));
        estado = texto("PC: verificando…", 26, Color.WHITE, true);
        raiz.addView(estado);

        LinearLayout botoes = linha();
        Button ligar = botao("LIGAR PC");
        ligar.setOnClickListener(v -> emRede(() -> PcControl.ligar(this)));
        botoes.addView(ligar);
        Button desligar = botao("DESLIGAR PC");
        desligar.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Desligar o PC?")
                .setMessage("Ele desliga em 30 segundos, com aviso na tela "
                        + "dele. Dá pra cancelar aqui ou com shutdown /a no PC.")
                .setPositiveButton("Desligar", (d, w) ->
                        emRede(() -> PcControl.desligar(this, false)))
                .setNegativeButton("Cancelar", null)
                .show());
        botoes.addView(desligar);
        Button cancelar = botao("CANCELAR DESLIGAR");
        cancelar.setOnClickListener(v ->
                emRede(() -> PcControl.desligar(this, true)));
        botoes.addView(cancelar);
        raiz.addView(botoes);

        resultado = texto("", 22, MainActivity.CINZA, false);
        raiz.addView(resultado);

        // Item 30: perfis spacedesk + reconectar 1 toque. O viewer e
        // fechado (sem API): perfil = instrucao exata; reconectar abre
        // o viewer e o Auto-reconnect dele faz o resto.
        raiz.addView(texto("QUARTA TELA (spacedesk)", 26,
                MainActivity.VERMELHO, true));
        TextView perfilInfo = texto(SpacedeskPerfis.instrucoes(this), 19,
                Color.WHITE, false);
        LinearLayout perfis = linha();
        for (int i = 0; i < SpacedeskPerfis.NOMES.length; i++) {
            final int idx = i;
            Button bp = botao(SpacedeskPerfis.NOMES[i]);
            bp.setOnClickListener(v -> {
                SpacedeskPerfis.escolher(this, idx);
                perfilInfo.setText(SpacedeskPerfis.instrucoes(this));
            });
            perfis.addView(bp);
        }
        Button reconectar = botao("RECONECTAR");
        reconectar.setOnClickListener(v -> resultado.setText(
                SpacedeskPerfis.reconectar(this)
                        ? "Abrindo o spacedesk Viewer (reconecta sozinho "
                                + "se o Auto-reconnect estiver ligado nele)."
                        : "spacedesk Viewer não instalado nesta Echo."));
        perfis.addView(reconectar);
        raiz.addView(perfis);
        raiz.addView(perfilInfo);

        // Item 45: caixa de som UPnP/DLNA (prototipo, so liga no toque).
        raiz.addView(texto("CAIXA DE SOM (UPnP)", 26,
                MainActivity.VERMELHO, true));
        TextView upnpInfo = texto(UpnpRendererService.estadoTexto(this), 19,
                Color.WHITE, false);
        LinearLayout upnpLinha = linha();
        Button upnpBotao = botao("LIGAR/DESLIGAR UPnP");
        upnpBotao.setOnClickListener(v -> {
            UpnpRendererService.alternar(this);
            handler.postDelayed(() -> {
                if (vivo) upnpInfo.setText(
                        UpnpRendererService.estadoTexto(this));
            }, 1200);
        });
        upnpLinha.addView(upnpBotao);
        raiz.addView(upnpLinha);
        raiz.addView(upnpInfo);

        campoUrl = campo("http://192.168.1.9:8790", prefs().getString("pc_url", ""),
                InputType.TYPE_TEXT_VARIATION_URI);
        raiz.addView(rotulo("Endereço do servidor no PC:"));
        raiz.addView(campoUrl);
        campoMac = campo("MAC da placa de rede (ex.: C8:7F:54:63:41:8F)",
                PcControl.mac(this), InputType.TYPE_CLASS_TEXT);
        raiz.addView(rotulo("MAC p/ Wake-on-LAN (aprende sozinho com o PC ligado):"));
        raiz.addView(campoMac);
        campoToken = campo(prefs().getString("pc_token", "").isEmpty()
                        ? "Token do pc-token.txt do PC (cola uma vez)"
                        : "Token configurado (vazio = manter)", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        raiz.addView(rotulo("Token p/ desligar:"));
        raiz.addView(campoToken);

        pcOuve = new CheckBox(this);
        pcOuve.setText("PC ouve junto (openWakeWord \"Ultron\"; mic vai só "
                + "pro PC na rede de casa)");
        pcOuve.setTextColor(Color.WHITE);
        pcOuve.setTextSize(20);
        pcOuve.setChecked(prefs().getBoolean("wake_pc", false));
        raiz.addView(pcOuve);

        boolean temChave = CerebroGemini.temChave(this);
        campoChave = campo(temChave
                        ? "Chave Gemini configurada (vazio = manter)"
                        : "Chave Gemini (cole aqui uma vez)", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        raiz.addView(rotulo("Cérebro Gemini:"));
        raiz.addView(campoChave);
        apagarChave = new CheckBox(this);
        apagarChave.setText("Apagar a chave Gemini desta Echo");
        apagarChave.setTextColor(Color.WHITE);
        apagarChave.setTextSize(20);
        apagarChave.setVisibility(temChave ? CheckBox.VISIBLE : CheckBox.GONE);
        raiz.addView(apagarChave);

        LinearLayout rodape = linha();
        Button salvar = botao("SALVAR");
        salvar.setOnClickListener(v -> salvar());
        rodape.addView(salvar);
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
        SharedPreferences.Editor ed = prefs().edit()
                .putString("pc_url", campoUrl.getText().toString().trim()
                        .replaceAll("/$", ""))
                .putString("pc_mac", campoMac.getText().toString().trim()
                        .toUpperCase().replace("-", ":"))
                .putBoolean("wake_pc", pcOuve.isChecked());
        String token = campoToken.getText().toString().trim();
        if (!token.isEmpty()) ed.putString("pc_token", token);
        String chave = campoChave.getText().toString().trim();
        if (apagarChave.isChecked()) ed.remove("gemini_chave");
        else if (!chave.isEmpty()) ed.putString("gemini_chave", chave);
        ed.apply();
        resultado.setText("Salvo.");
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

    private void atualizarEstado() {
        new Thread(() -> {
            boolean ligado = PcControl.pcLigado(this);
            handler.post(() -> {
                if (!vivo) return;
                estado.setText(ligado
                        ? "PC: LIGADO (" + PcControl.pcUrl(this) + ")"
                        : "PC: desligado ou servidor fora do ar");
                estado.setTextColor(ligado ? Color.parseColor("#3DDC84")
                        : MainActivity.VERMELHO);
                String mac = PcControl.mac(this);
                if (!mac.isEmpty() && campoMac.getText().toString().trim().isEmpty()) {
                    campoMac.setText(mac);
                }
            });
            handler.postDelayed(() -> { if (vivo) atualizarEstado(); }, 10000);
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

    private TextView rotulo(String t) {
        return texto(t, 20, MainActivity.CINZA, false);
    }

    private EditText campo(String dica, String valor, int tipo) {
        EditText e = new EditText(this);
        e.setHint(dica);
        e.setText(valor);
        e.setInputType(tipo);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(MainActivity.CINZA);
        e.setTextSize(22);
        return e;
    }

    private LinearLayout linha() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0, 10, 0, 10);
        return l;
    }

    private Button botao(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextColor(Color.WHITE);
        b.setTextSize(24);
        b.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, 92, 1f);
        lp.setMargins(8, 0, 8, 0);
        b.setLayoutParams(lp);
        return b;
    }
}
