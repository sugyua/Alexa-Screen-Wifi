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
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.Map;

/**
 * Item 21: tela LAMPADAS Tuya. QR grande p/ provisionar (plataforma
 * Tuya IoT / vincular conta do app), campos mascarados device_id +
 * local_key + IP por comodo (manual assistido), descoberta LAN,
 * controle local liga/desliga/brilho/cor. Chaves so nas prefs dela.
 */
public class LampadasActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView estado, resultado;
    private boolean vivo = true;
    private final EditText[][] campos = new EditText[3][3]; // id,key,ip
    private final java.util.Map<String, Button> botoesLampada = new java.util.HashMap<>();

    private SharedPreferences prefs() {
        return getSharedPreferences("ultron", MODE_PRIVATE);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);
        provisionar(getIntent());
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(48, 20, 48, 20);
        raiz.addView(texto("💡 LÂMPADAS Tuya", 40, MainActivity.VERMELHO, true));
        estado = texto("", 24, Color.WHITE, true);
        raiz.addView(estado);

        LinearLayout topo = new LinearLayout(this);
        topo.setOrientation(LinearLayout.HORIZONTAL);
        ImageView qr = new ImageView(this);
        try (InputStream in = getAssets().open("qr-tuya.png")) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            qr.setImageBitmap(bmp);
        } catch (Exception e) {
            android.util.Log.i(LampadasTuya.TAG, "qr asset falhou: " + e);
        }
        qr.setBackgroundColor(Color.WHITE);
        qr.setPadding(16, 16, 16, 16);
        topo.addView(qr, new LinearLayout.LayoutParams(430, 430));
        LinearLayout passos = new LinearLayout(this);
        passos.setOrientation(LinearLayout.VERTICAL);
        passos.setPadding(36, 0, 0, 0);
        passos.addView(texto(
                "Provisionar as chaves (1 vez):\n"
                + "1. Escaneia o QR (iot.tuya.com) e\n"
                + "   cria conta gratuita + projeto\n"
                + "   Cloud (Smart Home, Americas)\n"
                + "2. Devices > Link Tuya App Account\n"
                + "   > Add: aparece um QR la — le ele\n"
                + "   no app Tuya/Smart Life (Eu > scan)\n"
                + "   e confirma o login\n"
                + "3. As 3 lampadas aparecem no projeto:\n"
                + "   copia device_id + local_key de\n"
                + "   cada uma (ou me chama que extraio\n"
                + "   pelo PC e colo aqui via ADB)\n"
                + "4. Cola nos campos abaixo + SALVAR\n"
                + "   + DESCOBRIR NA REDE p/ os IPs\n"
                + "Depois: controle 100% local, sem\n"
                + "nuvem e sem PC. Voz: \"apaga a luz\n"
                + "do quarto/banheiro/cozinha\".",
                24, Color.WHITE, false));
        topo.addView(passos);
        raiz.addView(topo);

        for (int i = 0; i < 3; i++) {
            String comodo = LampadasTuya.COMODOS[i];
            raiz.addView(texto("Luz do " + comodo, 28, Color.WHITE, true));
            String[] rotulos = {"device_id", "local_key", "IP na rede"};
            for (int j = 0; j < 3; j++) {
                EditText e = new EditText(this);
                boolean tem = !prefs().getString(
                        "tuya_" + comodo + "_" + new String[]{"id","key","ip"}[j],
                        "").isEmpty();
                e.setHint(rotulos[j] + (tem ? " (configurado; vazio = manter)"
                        : " do " + comodo));
                if (j == 1) e.setInputType(InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                e.setTextColor(Color.WHITE);
                e.setHintTextColor(MainActivity.CINZA);
                e.setTextSize(21);
                campos[i][j] = e;
                raiz.addView(e);
            }
            LinearLayout linha = linha();
            Button liga = botao("💡 …");
            botoesLampada.put(comodo, liga);
            liga.setOnClickListener(v -> alternar(comodo, liga));
            linha.addView(liga);
            Button est = botao("ESTADO");
            est.setOnClickListener(v -> emRede(
                    () -> LampadasTuya.estado(this, comodo)));
            linha.addView(est);
            Button bri = botao("BRILHO 50%");
            bri.setOnClickListener(v -> emRede(
                    () -> LampadasTuya.brilho(this, comodo, 50)));
            linha.addView(bri);
            Button cor = botao("COR VERMELHA");
            cor.setOnClickListener(v -> emRede(() -> LampadasTuya.cor(
                    this, comodo, "000003e803e8")));
            linha.addView(cor);
            raiz.addView(linha);
        }

        LinearLayout acoes = linha();
        Button salvar = botao("SALVAR CHAVES");
        salvar.setOnClickListener(v -> salvar());
        acoes.addView(salvar);
        Button descobrir = botao("DESCOBRIR NA REDE");
        descobrir.setOnClickListener(v -> emRede(this::descobrir));
        acoes.addView(descobrir);
        raiz.addView(acoes);

        resultado = texto("", 22, MainActivity.CINZA, false);
        raiz.addView(resultado);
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

    @Override protected void onDestroy() { vivo = false; super.onDestroy(); }

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        provisionar(i);
        if (estado != null) atualizarEstado();
    }

    // Provisionamento via ADB (extrair-tuya.py): extras tuya_<comodo>_id/key
    // salvam direto nas prefs (commit sincrono) e disparam descoberta de IP.
    // tuya_limpar=1 apaga as chaves (limpeza de teste). Sem log de valores.
    private void provisionar(android.content.Intent intent) {
        android.os.Bundle ex = intent != null ? intent.getExtras() : null;
        if (ex == null) return;
        if ("1".equals(ex.getString("tuya_limpar"))) {
            SharedPreferences.Editor ed = prefs().edit();
            for (String comodo : LampadasTuya.COMODOS)
                for (String suf : new String[]{"id", "key", "ip"})
                    ed.remove("tuya_" + comodo + "_" + suf);
            ed.commit();
            android.util.Log.i(LampadasTuya.TAG, "provisionamento ADB: chaves limpas");
            return;
        }
        // Caminho robusto (21:14): arquivo JSON empurrado via adb push p/
        // pasta externa do app; le, salva, APAGA. Extras de intent via
        // shell mutilavam local_key com aspas/caractere especial.
        java.util.Map<String, String> valores = new java.util.HashMap<>();
        String via = "intent";
        if ("1".equals(ex.getString("tuya_arquivo"))) {
            via = "arquivo";
            java.io.File f = new java.io.File(getExternalFilesDir(null),
                    "tuya-provisao.json");
            try {
                String txt = new String(java.nio.file.Files.readAllBytes(
                        f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                org.json.JSONObject j = new org.json.JSONObject(txt);
                java.util.Iterator<String> it = j.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    valores.put(k, j.optString(k, ""));
                }
            } catch (Exception e) {
                android.util.Log.i(LampadasTuya.TAG,
                        "provisionamento arquivo falhou: " + e);
            } finally {
                boolean apagou = f.delete();
                android.util.Log.i(LampadasTuya.TAG,
                        "provisionamento arquivo apagado=" + apagou);
            }
        } else {
            if (!ex.containsKey("tuya_quarto_id")) return;
            for (String comodo : LampadasTuya.COMODOS)
                for (String suf : new String[]{"id", "key", "ip"}) {
                    String v = ex.getString("tuya_" + comodo + "_" + suf);
                    if (v != null) valores.put("tuya_" + comodo + "_" + suf, v);
                }
        }
        SharedPreferences.Editor ed = prefs().edit();
        int n = 0;
        StringBuilder tam = new StringBuilder();
        for (String comodo : LampadasTuya.COMODOS) {
            for (String suf : new String[]{"id", "key", "ip"}) {
                String v = valores.get("tuya_" + comodo + "_" + suf);
                if (v != null && !v.trim().isEmpty()) {
                    ed.putString("tuya_" + comodo + "_" + suf, v.trim());
                    n++;
                    tam.append(comodo).append("/").append(suf).append("=")
                       .append(v.trim().length()).append(" ");
                }
            }
        }
        boolean ok = ed.commit();
        android.util.Log.i(LampadasTuya.TAG, "provisionamento ADB via " + via
                + ": " + n + " campo(s) [" + tam + "], commit=" + ok
                + ", resumo=" + LampadasTuya.resumo(this));
        new Thread(() -> {
            descobrir();
            android.util.Log.i(LampadasTuya.TAG, "descoberta pos-provisao ok");
            handler.post(() -> { if (vivo && estado != null) atualizarEstado(); });
        }).start();
    }

    private void salvar() {
        SharedPreferences.Editor ed = prefs().edit();
        String[] sufixos = {"id", "key", "ip"};
        int salvos = 0;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                String v = campos[i][j].getText().toString().trim();
                if (!v.isEmpty()) {
                    ed.putString("tuya_" + LampadasTuya.COMODOS[i]
                            + "_" + sufixos[j], v);
                    campos[i][j].setText("");
                    salvos++;
                }
            }
        }
        ed.apply();
        resultado.setText(salvos == 0 ? "Nada pra salvar (campos vazios)."
                : "Salvo (" + salvos + " campo(s)). Testa ESTADO em cada luz.");
        atualizarEstado();
    }

    private String descobrir() {
        Map<String, String> achados = LampadasTuya.descobrir();
        if (achados.isEmpty())
            return "Nenhuma lampada Tuya ouvida na rede (broadcast pode "
                    + "estar bloqueado; IP manual funciona).";
        SharedPreferences.Editor ed = prefs().edit();
        int casados = 0;
        StringBuilder sb = new StringBuilder("Achadas na rede: ");
        for (Map.Entry<String, String> e : achados.entrySet()) {
            sb.append(e.getValue()).append(" ");
            for (String comodo : LampadasTuya.COMODOS) {
                if (e.getKey().equals(prefs().getString(
                        "tuya_" + comodo + "_id", ""))) {
                    ed.putString("tuya_" + comodo + "_ip", e.getValue());
                    casados++;
                }
            }
        }
        ed.apply();
        handler.post(this::atualizarEstado);
        return sb + "(" + achados.size() + " aparelho(s), " + casados
                + " casado(s) com os comodos e IP salvo).";
    }

    private interface Acao { String run(); }

    private void emRede(Acao acao) {
        resultado.setText("…");
        new Thread(() -> {
            String r = acao.run();
            handler.post(() -> { if (vivo) resultado.setText(r); });
        }).start();
    }

    private void alternar(String comodo, Button btn) {
        btn.setText("💡 …");
        new Thread(() -> {
            Boolean atual = LampadasTuya.estadoLigada(this, comodo);
            boolean destino = atual == null || !atual;
            String r = LampadasTuya.ligar(this, comodo, destino);
            try { Thread.sleep(700); } catch (Exception ignored) {}
            Boolean novo = LampadasTuya.estadoLigada(this, comodo);
            handler.post(() -> {
                if (!vivo) return;
                btn.setText("💡 " + ((novo != null ? novo : destino) ? "ON" : "OFF"));
                resultado.setText(r);
            });
        }).start();
    }

    private void atualizarEstado() {
        estado.setText(LampadasTuya.resumo(this));
        new Thread(() -> {
            for (String comodo : LampadasTuya.COMODOS) {
                Boolean l = LampadasTuya.estadoLigada(this, comodo);
                handler.post(() -> {
                    Button btn = botoesLampada.get(comodo);
                    if (vivo && btn != null)
                        btn.setText("💡 " + (l == null ? "?" : l ? "ON" : "OFF"));
                });
            }
        }).start();
    }

    private TextView texto(String t, int tam, int cor, boolean negrito) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(tam); v.setTextColor(cor);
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
        b.setText(t); b.setTextColor(Color.WHITE); b.setTextSize(22);
        b.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 92, 1f);
        lp.setMargins(8, 0, 8, 0);
        b.setLayoutParams(lp);
        return b;
    }
}
