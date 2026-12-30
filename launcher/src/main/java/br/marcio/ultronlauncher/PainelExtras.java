package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Secao de configuracao dos itens 21/22/26/28/29/42 p/ a tela CASA
 * (1 linha de gancho no CasaActivity). Tudo que age sozinho nasce
 * desligado e so liga aqui, na mao do Marcio.
 */
final class PainelExtras {
    private PainelExtras() {}

    static View criar(Activity a) {
        LinearLayout caixa = new LinearLayout(a);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.addView(titulo(a, "🤖 Automações passivas (item 21)"));
        caixa.addView(texto(a, "Desligadas por padrão. Cooldown 30 min, "
                + "condição sustentada 10 min, sem sensor = sem ação.", 20));
        caixa.addView(check(a, "auto_ausencia_luzes", false,
                "Sem ninguém há 30 min (presença) → apagar luzes"));
        caixa.addView(check(a, "auto_ausencia_ar", false,
                "Sem ninguém há 60 min (presença) → desligar o ar"));
        caixa.addView(check(a, "auto_temp_ar", false,
                "Quarto ≥29°C por 10 min → ligar ar em 23°C"));
        caixa.addView(check(a, "auto_umidade_aviso", false,
                "Umidade banheiro ≥75% → só avisar (precisa sensor BLE)"));
        caixa.addView(texto(a, Automacoes.ultimoResumo, 19));

        caixa.addView(titulo(a, "📈 Histórico (item 22)"));
        caixa.addView(check(a, "historico_ligado", true,
                "Guardar temp/lux/uso ar-luz (5 em 5 min, 7 dias)"));
        List<Historico.Amostra> amostras = Historico.ler(a);
        caixa.addView(texto(a, Historico.resumo(amostras,
                System.currentTimeMillis()), 20));
        Historico.MiniGrafico grafico = new Historico.MiniGrafico(a);
        grafico.definir(Historico.pontos(amostras, "temp", 96));
        caixa.addView(grafico, new LinearLayout.LayoutParams(-1, 140));
        caixa.addView(texto(a, "Gráfico: temperatura do quarto (buraco = "
                + "sem leitura do ar).", 18));

        caixa.addView(titulo(a, "🌦️ Clima 5 dias — Penha (item 42)"));
        String alerta = Clima5.alertaCache(a);
        if (!alerta.isEmpty()) caixa.addView(texto(a, alerta, 24));
        caixa.addView(texto(a, Clima5.resumoCache(a), 22));
        Clima5.atualizarSeVelho(a);

        caixa.addView(titulo(a, "🖼️ Repouso e tela (itens 26/28/29)"));
        caixa.addView(check(a, "screensaver_ligado", false,
                "Screensaver contextual após 5 min sem toque "
                + "(rosto/clima/capa; toque volta)"));
        caixa.addView(check(a, "noturno_inteligente", false,
                "Noturno inteligente: apaga cedo se escuro+ausente; "
                + "00h–06h presença não acorda (só wake/alarme/toque)"));
        caixa.addView(check(a, "tela_presenca_ligado", true,
                "Tela segue presença/luz (ausente escurece; escuro+"
                + "ausente quase apaga; 4ª tela sempre 100%)"));
        return caixa;
    }

    private static SharedPreferences prefs(Activity a) {
        return a.getSharedPreferences("ultron", Activity.MODE_PRIVATE);
    }
    private static CheckBox check(Activity a, String chave, boolean padrao,
                                  String rotulo) {
        CheckBox cb = new CheckBox(a);
        cb.setText(rotulo);
        cb.setTextSize(22);
        cb.setTextColor(Color.WHITE);
        cb.setChecked(prefs(a).getBoolean(chave, padrao));
        cb.setOnCheckedChangeListener((v, on) ->
                prefs(a).edit().putBoolean(chave, on).apply());
        return cb;
    }
    private static TextView titulo(Activity a, String s) {
        TextView t = texto(a, s, 28);
        t.setTextColor(MainActivity.VERMELHO);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 28, 0, 6);
        return t;
    }
    private static TextView texto(Activity a, String s, int sp) {
        TextView t = new TextView(a);
        t.setText(s); t.setTextSize(sp);
        t.setTextColor(sp <= 20 ? MainActivity.CINZA : Color.WHITE);
        return t;
    }
}
