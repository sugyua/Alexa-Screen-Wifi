package br.marcio.ultronlauncher;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.JavascriptInterface;
import android.webkit.WebViewClient;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;

/**
 * Painel standalone embutido (assets) em WebView do proprio app:
 * contexto do app libera microfone/camera sem depender de HTTPS.
 */
public class PainelActivity extends Activity {
    private WebView web;
    private RostoView rosto;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        pedirPermissoes();

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        // Painel foi desenhado em 1280x800 px CSS: compensa a densidade da tela.
        float densidade = getResources().getDisplayMetrics().density;
        web.setInitialScale(Math.round(100f / densidade));
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest pedido) {
                pedido.grant(pedido.getResources());
            }
        });
        final String aba = getIntent().getStringExtra("aba");
        final boolean wake = getIntent().getBooleanExtra("wake", false);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                if (aba != null && !aba.equals("painel")) {
                    v.evaluateJavascript("mostrarAba('" + aba + "')", null);
                }
                if (wake) {
                    // acordou pela voz: ja comeca a ouvir a pergunta
                    v.postDelayed(() -> v.evaluateJavascript(
                            "var b=document.getElementById('falar');"
                            + "if(b&&!b.disabled)b.click();", null), 600);
                }
            }
        });
        // rosto animado: a pagina avisa o estado (ouvindo/pensando/falando/erro)
        rosto = new RostoView(this);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public void estado(final String e) {
                runOnUiThread(() -> rosto.setEstado(e));
            }
        }, "UltronRosto");

        // cerebro Gemini direto na Echo (item 14): chave nas prefs dela,
        // chamada HTTPS sem PC; null devolve p/ pagina cair no PC reserva.
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public boolean temChave() {
                return CerebroGemini.temChave(PainelActivity.this);
            }
            @JavascriptInterface public void perguntar(final String msg,
                    final int id) {
                new Thread(() -> {
                    // item 17: "liga/desliga o pc" executa aqui, sem cerebro
                    String r = PcControl.comandoVoz(PainelActivity.this, msg);
                    if (r == null)
                        r = LampadasTuya.comandoVoz(PainelActivity.this, msg);
                    if (r == null)
                        r = ArLg.comandoVoz(PainelActivity.this, msg);
                    if (r == null)
                        r = CerebroGemini.perguntar(PainelActivity.this, msg);
                    String js = "window.__cerebroResp&&window.__cerebroResp(" + id
                            + "," + (r == null ? "null"
                                    : org.json.JSONObject.quote(r)) + ")";
                    runOnUiThread(() -> web.evaluateJavascript(js, null));
                }).start();
            }
            @JavascriptInterface public void falar(final String texto) {
                new Thread(() -> CerebroGemini.falar(PainelActivity.this, texto))
                        .start();
            }
        }, "UltronCerebro");
        web.loadUrl("file:///android_asset/painel-standalone.html");
        raiz.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if ("ultron".equals(aba)) {
            FrameLayout.LayoutParams lpRosto = new FrameLayout.LayoutParams(330, 330);
            lpRosto.gravity = Gravity.TOP | Gravity.RIGHT;
            lpRosto.setMargins(0, 8, 24, 0);
            raiz.addView(rosto, lpRosto);
        }

        Button voltar = new Button(this);
        voltar.setText("< INICIO");
        voltar.setTextColor(Color.WHITE);
        voltar.setBackground(MainActivity.fundoBotao());
        voltar.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(190, 76);
        lp.setMargins(16, 16, 0, 0);
        raiz.addView(voltar, lp);
        setContentView(raiz);
    }

    private void pedirPermissoes() {
        String[] perms = {Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA};
        boolean falta = false;
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) falta = true;
        }
        if (falta) requestPermissions(perms, 1);
    }

    @Override protected void onDestroy() {
        if (web != null) web.destroy();
        // saindo da tela do painel/voz: devolve o mic p/ a wake word
        if (WakeService.ligado(this)) {
            startService(new android.content.Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_RETOMAR));
        }
        super.onDestroy();
    }
}
