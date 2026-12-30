package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;

/** Dashboard do canal Histórias da Madrugada (ideia 9).
 *  Dados publicos buscados pelo servidor do PC (/api/canal); a Echo guarda
 *  o ultimo JSON e mostra a IDADE do dado. Sem PC, mostra o salvo com a
 *  idade — nunca numero velho fingindo ser ao vivo. */
public class CanalActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView ytTxt, ttTxt, igTxt, ultimoTxt, idadeTxt, deltaTxt; // item 43
    private boolean aberta = true;

    private TextView texto(String t, int sp, int cor, boolean negrito) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(sp); v.setTextColor(cor);
        if (negrito) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        MainActivity.imersivo(this);
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(48, 28, 48, 28);

        raiz.addView(texto("HISTÓRIAS DA MADRUGADA", 30, MainActivity.VERMELHO, true));
        idadeTxt = texto("carregando...", 18, Color.parseColor("#9E9E9E"), false);
        raiz.addView(idadeTxt);

        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        linha.setPadding(0, 24, 0, 0);
        ytTxt = cartao(linha, "YouTube");
        ttTxt = cartao(linha, "TikTok");
        igTxt = cartao(linha, "Instagram");
        raiz.addView(linha);

        ultimoTxt = texto("", 24, Color.WHITE, false);
        ultimoTxt.setPadding(0, 28, 0, 0);
        raiz.addView(ultimoTxt);
        deltaTxt = texto("", 22, Color.parseColor("#FFB300"), false);
        deltaTxt.setPadding(0, 16, 0, 0);
        raiz.addView(deltaTxt);

        Button atualizar = new Button(this);
        atualizar.setText("ATUALIZAR AGORA");
        atualizar.setTextSize(20); atualizar.setTextColor(Color.WHITE);
        atualizar.setTypeface(Typeface.DEFAULT_BOLD);
        atualizar.setBackground(MainActivity.fundoBotao());
        atualizar.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(420, 60);
        lp.topMargin = 28;
        atualizar.setLayoutParams(lp);
        atualizar.setOnClickListener(v -> buscar(true));
        raiz.addView(atualizar);
        setContentView(raiz);

        mostrarSalvo();
        buscar(false);
        agendar();
    }

    private TextView cartao(LinearLayout pai, String titulo) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(MainActivity.fundoBotao());
        c.setPadding(24, 18, 24, 18);
        c.addView(texto(titulo, 22, MainActivity.VERMELHO, true));
        TextView corpo = texto("—", 26, Color.WHITE, true);
        c.addView(corpo);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(8, 0, 8, 0);
        c.setLayoutParams(lp);
        pai.addView(c);
        return corpo;
    }

    private void agendar() {
        handler.postDelayed(() -> { if (aberta) { buscar(false); agendar(); } },
                15 * 60 * 1000L);
    }

    @Override protected void onDestroy() { aberta = false; super.onDestroy(); }

    private SharedPreferences prefs() { return WakeService.prefs(this); }

    private void mostrarSalvo() {
        String salvo = prefs().getString("canal_json", "");
        if (!salvo.isEmpty()) {
            try { mostrar(new JSONObject(salvo), true); } catch (Exception ignored) { }
        }
    }

    private void buscar(boolean forcar) {
        final String pc = prefs().getString("pc_url", "");
        if (pc.isEmpty()) {
            idadeTxt.setText("PC não configurado (botão PC na inicial) — mostrando último dado salvo");
            return;
        }
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                        pc + "/api/canal" + (forcar ? "?forcar=1" : "")).openConnection();
                c.setConnectTimeout(4000); c.setReadTimeout(30000);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(
                        c.getInputStream(), StandardCharsets.UTF_8))) {
                    String l; while ((l = r.readLine()) != null) sb.append(l);
                }
                JSONObject dados = new JSONObject(sb.toString());
                prefs().edit().putString("canal_json", dados.toString()).apply();
                handler.post(() -> mostrar(dados, false));
            } catch (Exception e) {
                handler.post(() -> idadeTxt.setText(
                        "PC não respondeu — mostrando último dado salvo (idade abaixo)"));
            }
        }).start();
    }

    private String num(JSONObject o, String campo) {
        if (o == null || o.isNull(campo)) return "—";
        return NumberFormat.getInstance(new Locale("pt", "BR"))
                .format(o.optLong(campo));
    }

    private void mostrar(JSONObject d, boolean salvo) {
        deltaTxt.setText(CanalDelta.registrarEResumir(this, d)); // item 43
        long coletado = d.optLong("coletado_em", 0);
        long idadeS = Math.max(0, System.currentTimeMillis() / 1000 - coletado);
        String idade = idadeS < 90 ? "agora há pouco"
                : idadeS < 3600 ? "há " + (idadeS / 60) + " min"
                : idadeS < 86400 ? "há " + (idadeS / 3600) + " h"
                : "há " + (idadeS / 86400) + " dia(s)";
        idadeTxt.setText("atualizado " + idade + (salvo ? " (dado salvo na Echo)" : "")
                + " · fonte: páginas públicas via PC");
        idadeTxt.setTextColor(idadeS > 3600 ? Color.parseColor("#FFB300")
                : Color.parseColor("#9E9E9E"));

        JSONObject yt = d.optJSONObject("youtube");
        if (yt != null) {
            String hoje = d.isNull("views_hoje") ? ""
                    : "\n+" + num(d, "views_hoje") + " views hoje";
            ytTxt.setText(num(yt, "inscritos") + " inscritos\n"
                    + num(yt, "views_total") + " views"
                    + (yt.optBoolean("views_total_parcial") ? " (shorts listados)" : "")
                    + "\n" + num(yt, "videos") + " vídeos" + hoje);
            JSONObject ult = yt.optJSONObject("ultimo");
            JSONObject top = yt.optJSONObject("top");
            StringBuilder sb = new StringBuilder();
            if (ult != null) sb.append("Último: ").append(ult.optString("titulo"))
                    .append(" — ").append(num(ult, "views")).append(" views");
            if (top != null) sb.append("\nTop: ").append(top.optString("titulo"))
                    .append(" — ").append(num(top, "views")).append(" views");
            ultimoTxt.setText(sb.toString());
        } else {
            ytTxt.setText("sem dado\n(fonte falhou)");
        }
        JSONObject tt = d.optJSONObject("tiktok");
        ttTxt.setText(tt == null ? "sem dado\n(fonte falhou)"
                : num(tt, "seguidores") + " seguidores\n"
                + num(tt, "curtidas") + " curtidas\n"
                + num(tt, "videos") + " vídeos");
        JSONObject ig = d.optJSONObject("instagram");
        igTxt.setText(ig == null ? "indisponível\n(público bloqueado\nsem login)"
                : num(ig, "seguidores") + " seguidores");
    }
}
