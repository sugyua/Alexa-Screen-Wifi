package br.marcio.ultronlauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tela inicial Ultron: relogio/clima autonomos; PC so adiciona. */
public class MainActivity extends Activity {
    static final int VERMELHO = Color.parseColor("#E10600");
    static final int CINZA = Color.parseColor("#9A9A9A");
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService rede = Executors.newSingleThreadExecutor();
    private TextView relogio, data, clima, wakeEstado, proximoAviso, ultimoOuvido, presencaEstado, pomoEstado, sairEstado, noturnoEstado;
    private FrameLayout overlayNoturno;
    private TextView relogioMinimo;
    private long noturnoDesde = 0, relogioMinimoAte = 0;
    private Brilho brilho;
    private LinearLayout caixaAlbum;
    private ImageView capaAlbum;
    private TextView tituloMusica, artistaMusica;
    private String capaAtual = "";
    private LinearLayout raiz;

    static void imersivo(Activity a) {
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        a.getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    static GradientDrawable fundoBotao() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor("#141414"));
        g.setCornerRadius(18f);
        g.setStroke(2, VERMELHO);
        return g;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Atualizacao.autoteste(this);
        TtsLocal.registrarMotor(new MotorSherpa(this));
        aplicarIntent(getIntent());
        imersivo(this);
        raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(48, 6, 48, 6);

        TextView titulo = texto("ULTRON", 24, VERMELHO, true);
        titulo.setLetterSpacing(0.35f);
        raiz.addView(titulo);

        relogio = texto("--:--:--", 50, Color.WHITE, true);
        raiz.addView(relogio);
        data = texto("", 26, CINZA, false);
        raiz.addView(data);
        clima = texto("Clima carregando…", 26, Color.WHITE, false);
        raiz.addView(clima);
        wakeEstado = texto("", 22, CINZA, false);
        wakeEstado.setOnClickListener(v -> alternarWake());
        wakeEstado.setOnLongClickListener(v -> { cicloSensibilidade(); return true; });
        raiz.addView(wakeEstado);
        proximoAviso = texto("", 22, CINZA, false);
        proximoAviso.setOnClickListener(v -> abrir("avisos"));
        raiz.addView(proximoAviso);
        ultimoOuvido = texto("", 18, CINZA, false);
        raiz.addView(ultimoOuvido);
        presencaEstado = texto("", 18, CINZA, false);
        presencaEstado.setOnClickListener(v -> alternarPresenca());
        presencaEstado.setOnLongClickListener(v -> { alternarVigia(); return true; });
        raiz.addView(presencaEstado);
        pomoEstado = texto("", 18, CINZA, false);
        pomoEstado.setOnClickListener(v -> abrir("pomodoro"));
        raiz.addView(pomoEstado);
        sairEstado = texto("", 18, CINZA, false);
        sairEstado.setOnClickListener(v -> abrir("sair"));
        raiz.addView(sairEstado);
        noturnoEstado = texto("", 18, CINZA, false);
        noturnoEstado.setOnClickListener(v -> abrir("noturno"));
        noturnoEstado.setOnLongClickListener(v -> {
            Noturno.apagarAgora(); return true;
        });
        raiz.addView(noturnoEstado);

        GridLayout grade = new GridLayout(this);
        grade.setColumnCount(4);
        grade.setPadding(0, 4, 0, 0);
        // Grade enxuta (pedido 29/12): essenciais + MAIS abre o resto.
        // Dispositivos moram no hub CASA; nada foi removido.
        String[][] botoes = {
                {"🏠 CASA", "casa"}, {"ULTRON", "ultron"},
                {"MÚSICA", "musica"}, {"QUARTA TELA", "quarta"},
                {"PAINEL", "painel"}, {"AVISOS", "avisos"},
                {"APPS", "apps"}, {"MAIS ▾", "mais"}};
        String[][] extras = {
                {"GATOS", "camera"}, {"PC", "pc"},
                {"INTERFONE", "interfone"}, {"PRESENÇA", "presenca"},
                {"POMODORO", "pomodoro"}, {"CANAL", "canal"},
                {"ROSTO", "rosto"}, {"SAIR", "sair"},
                {"CONFIGURAÇÕES", "config"},
                {"🌙 NOTURNO", "noturno"}, {"🎙 TREINAR", "treinar"}};
        GridLayout gradeExtra = new GridLayout(this);
        gradeExtra.setColumnCount(4);
        gradeExtra.setVisibility(View.GONE);
        for (String[] par : botoes) {
            Button btn = new Button(this);
            btn.setText(par[0]);
            btn.setTextSize(22);
            btn.setPadding(0, 0, 0, 0);
            btn.setTextColor(Color.WHITE);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setBackground(fundoBotao());
            btn.setAllCaps(false);
            final String acao = par[1];
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = 56;
            lp.columnSpec = ("noturno".equals(acao)
                    || "treinar".equals(acao))
                    ? GridLayout.spec(GridLayout.UNDEFINED, 2, 1f)
                    : GridLayout.spec(GridLayout.UNDEFINED, 1f);
            lp.setMargins(6, 5, 6, 5);
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> {
                if ("mais".equals(acao)) {
                    boolean abrirExtra = gradeExtra.getVisibility() != View.VISIBLE;
                    gradeExtra.setVisibility(abrirExtra ? View.VISIBLE : View.GONE);
                    btn.setText(abrirExtra ? "MAIS ▴" : "MAIS ▾");
                } else abrir(acao);
            });
            grade.addView(btn);
        }
        raiz.addView(grade);
        for (String[] par : extras) {
            Button btn = new Button(this);
            btn.setText(par[0]);
            btn.setTextSize(19);
            btn.setPadding(0, 0, 0, 0);
            btn.setTextColor(Color.WHITE);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setBackground(fundoBotao());
            btn.setAllCaps(false);
            final String acao = par[1];
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = 44;
            lp.columnSpec = ("noturno".equals(acao)
                    || "treinar".equals(acao))
                    ? GridLayout.spec(GridLayout.UNDEFINED, 2, 1f)
                    : GridLayout.spec(GridLayout.UNDEFINED, 1f);
            lp.setMargins(6, 4, 6, 4);
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> abrir(acao));
            gradeExtra.addView(btn);
        }
        raiz.addView(gradeExtra);

        // capa do album (Spotify/midia) no canto superior direito
        caixaAlbum = new LinearLayout(this);
        caixaAlbum.setOrientation(LinearLayout.VERTICAL);
        caixaAlbum.setGravity(Gravity.CENTER_HORIZONTAL);
        capaAlbum = new ImageView(this);
        capaAlbum.setScaleType(ImageView.ScaleType.CENTER_CROP);
        capaAlbum.setBackground(fundoBotao());
        capaAlbum.setOnClickListener(v -> abrir("musica")); // capa abre a tela de musica gigante
        caixaAlbum.addView(capaAlbum, new LinearLayout.LayoutParams(292, 164));
        tituloMusica = texto("", 18, Color.WHITE, true);
        tituloMusica.setGravity(Gravity.CENTER);
        tituloMusica.setMaxLines(3);
        tituloMusica.setEllipsize(android.text.TextUtils.TruncateAt.END);
        caixaAlbum.addView(tituloMusica, new LinearLayout.LayoutParams(300, -2));
        artistaMusica = texto("", 16, CINZA, false);
        artistaMusica.setGravity(Gravity.CENTER);
        artistaMusica.setMaxLines(2);
        artistaMusica.setEllipsize(android.text.TextUtils.TruncateAt.END);
        caixaAlbum.addView(artistaMusica, new LinearLayout.LayoutParams(300, -2));
        caixaAlbum.setVisibility(View.GONE);

        FrameLayout moldura = new FrameLayout(this);
        moldura.setBackgroundColor(Color.BLACK);
        moldura.addView(raiz, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams lpAlbum = new FrameLayout.LayoutParams(304, -2);
        lpAlbum.gravity = Gravity.TOP | Gravity.RIGHT;
        lpAlbum.setMargins(0, 16, 24, 0);
        moldura.addView(caixaAlbum, lpAlbum);
        // overlay do modo noturno: preto total por cima de tudo
        overlayNoturno = new FrameLayout(this);
        overlayNoturno.setBackgroundColor(Color.BLACK);
        overlayNoturno.setVisibility(View.GONE);
        relogioMinimo = texto("", 90, Color.parseColor("#5A0A08"), true);
        relogioMinimo.setGravity(Gravity.CENTER);
        relogioMinimo.setVisibility(View.GONE);
        overlayNoturno.addView(relogioMinimo,
                new FrameLayout.LayoutParams(-1, -1));
        overlayNoturno.setOnClickListener(v -> toqueNoturno());
        moldura.addView(overlayNoturno, new FrameLayout.LayoutParams(-1, -1));
        setContentView(moldura);
        tique();
        buscarClima();
        verificarPc();
        WakeService.iniciarSeLigado(this);
        OverlayVozService.iniciar(this);
        InterfoneService.iniciar(this);
        PresencaService.iniciarSeLigada(this);
        Sair.agendar(this);
        Sair.atualizarSeVelha(this);
        brilho = new Brilho(this);
        brilho.comecar();
    }

    private TextView texto(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void abrir(String acao) {
        switch (acao) {
            case "painel": case "ultron": case "camera": {
                Intent i = new Intent(this, PainelActivity.class);
                i.putExtra("aba", acao.equals("camera") ? "camera" : acao);
                startActivity(i);
                break;
            }
            case "casa":
                startActivity(new Intent(this, CasaActivity.class));
                break;
            case "quarta": {
                Intent i = intentSpacedesk();
                if (i == null) i = getPackageManager()
                        .getLaunchIntentForPackage("br.marcio.alexascreen");
                if (i != null) startActivity(i);
                else aviso("spacedesk Viewer não instalado nesta Echo ainda.");
                break;
            }
            case "avisos":
                startActivity(new Intent(this, AvisosActivity.class));
                break;
            case "presenca":
                alternarPresenca();
                break;
            case "pomodoro":
                startActivity(new Intent(this, PomodoroActivity.class));
                break;
            case "sair":
                startActivity(new Intent(this, SairActivity.class));
                break;
            case "rosto":
                startActivity(new Intent(this, RostoActivity.class));
                break;
            case "musica":
                startActivity(new Intent(this, MusicaActivity.class));
                break;
            case "canal":
                startActivity(new Intent(this, CanalActivity.class));
                break;
            case "interfone":
                startActivity(new Intent(this, InterfoneActivity.class));
                break;
            case "apps":
                startActivity(new Intent(this, AppsActivity.class));
                break;
            case "config":
                startActivity(new Intent(Settings.ACTION_SETTINGS));
                break;
            case "pc":
                startActivity(new Intent(this, PcActivity.class));
                break;
            case "noturno":
                startActivity(new Intent(this, NoturnoActivity.class));
                break;
            case "treinar":
                startActivity(new Intent(this, TreinarActivity.class));
                break;
        }
    }

    /** spacedesk Viewer instalado? Procura por pacotes conhecidos e rotulo. */
    private Intent intentSpacedesk() {
        String[] pacotes = {"ph.spacedesk.beta", "com.datronicsoft.spacedesk",
                "ph.spacedesk.viewer", "com.spacedesk.viewer"};
        for (String pacote : pacotes) {
            Intent i = getPackageManager().getLaunchIntentForPackage(pacote);
            if (i != null) {
                android.util.Log.i("UltronQuartaTela", "spacedesk: " + pacote);
                return i;
            }
        }
        try {
            for (android.content.pm.ApplicationInfo app
                    : getPackageManager().getInstalledApplications(0)) {
                String rotulo = String.valueOf(
                        getPackageManager().getApplicationLabel(app)).toLowerCase();
                if (rotulo.contains("spacedesk")) {
                    Intent i = getPackageManager()
                            .getLaunchIntentForPackage(app.packageName);
                    if (i != null) {
                        android.util.Log.i("UltronQuartaTela",
                                "spacedesk por rotulo: " + app.packageName);
                        return i;
                    }
                }
            }
        } catch (Exception e) {
            android.util.Log.w("UltronQuartaTela", "busca spacedesk", e);
        }
        return null;
    }

    private void alternarWake() {
        if ("pausado".equals(WakeService.estado)) {
            startService(new Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_RETOMAR));
            return;
        }
        if (WakeService.ligado(this)) {
            startService(new Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_DESLIGAR));
        } else {
            WakeService.iniciarSeLigado(this);
            // iniciarSeLigado respeita a pref; forca ligar:
            prefs().edit().putBoolean("wake_ligado", true).apply();
            WakeService.iniciarSeLigado(this);
        }
    }

    private void cicloSensibilidade() {
        int atual = prefs().getInt("wake_sensibilidade", 2);
        int novo = (atual + 1) % 3;
        prefs().edit().putInt("wake_sensibilidade", novo).apply();
        String[] nomes = {"estrita (menos falso positivo)", "normal",
                "sensivel (acorda mais facil)"};
        aviso("Sensibilidade do wake: " + nomes[novo]);
    }

    private void atualizarWake() {
        if (wakeEstado == null) return;
        String txt;
        int cor = CINZA;
        switch (WakeService.estado) {
            case "escutando":
                txt = "\u25CF Mic pronto: toque na bolinha p/ falar (wake desligado)"
                        + (WakeService.pcStreamAtivo
                           && System.currentTimeMillis()
                              - WakeService.pcUltimoPollOk < 10000
                           ? " · \u25CF PC ouvindo junto" : "");
                cor = VERMELHO;
                break;
            case "baixando":
                txt = "Wake: baixando modelo de voz " + WakeService.progressoDownload + "% (so na 1a vez)";
                break;
            case "preparando": txt = "Wake: preparando modelo de voz..."; break;
            case "pausado": txt = "Wake PAUSADO: " + WakeService.estadoDetalhe + " — retoma sozinho (toque p/ retomar ja)"; cor = Color.parseColor("#FFB300"); break;
            case "erro": txt = "Wake: erro, tentando de novo (toque p/ desligar)"; break;
            default: txt = "Wake desligado (toque p/ ligar e falar \"Ultron\" ou \"Alexa\")";
        }
        wakeEstado.setText(txt);
        wakeEstado.setTextColor(cor);
    }

    private void abrirSpotify() {
        Intent i = getPackageManager().getLaunchIntentForPackage("com.spotify.music");
        if (i != null) startActivity(i);
        else aviso("Spotify nao instalado nesta Echo ainda.");
    }

    private void atualizarAlbum() {
        if (caixaAlbum == null) return;
        if ("simulacao".equals(capaAtual)) return;
        boolean tem = MidiaListener.controle != null
                && (!MidiaListener.titulo.isEmpty() || MidiaListener.capa != null);
        if (!tem) {
            if (caixaAlbum.getVisibility() != View.GONE) caixaAlbum.setVisibility(View.GONE);
            reservarEspacoAlbum(false);
            capaAtual = "";
            return;
        }
        caixaAlbum.setVisibility(View.VISIBLE);
        reservarEspacoAlbum(true);
        String chave = MidiaListener.pacote + "|" + MidiaListener.titulo
                + "|" + MidiaListener.fonte + "|" + (MidiaListener.capa != null);
        if (!chave.equals(capaAtual)) {
            capaAtual = chave;
            // YouTube: thumb 16:9 inteira, sem cortar as laterais;
            // Spotify/musica: capa quadrada.
            boolean yt = "YouTube".equals(MidiaListener.fonte);
            capaAlbum.setLayoutParams(new LinearLayout.LayoutParams(
                    yt ? 292 : 220, yt ? 164 : 220));
            android.graphics.Bitmap img = MidiaListener.capaOuLogo();
            if (img != null) capaAlbum.setImageBitmap(img);
            else capaAlbum.setImageResource(android.R.drawable.ic_media_play);
            tituloMusica.setText(MidiaListener.titulo);
            artistaMusica.setText(MidiaListener.fonte.isEmpty()
                    ? MidiaListener.artista
                    : MidiaListener.fonte + (MidiaListener.artista.isEmpty()
                            ? "" : " · " + MidiaListener.artista));
        }
    }

    /** Com o mostrador de midia visivel, as linhas da esquerda param
     *  antes dele (nada fica cortado atras da thumb). */
    private void reservarEspacoAlbum(boolean visivel) {
        int dir = visivel ? 330 : 0;
        if (clima != null) clima.setPadding(0, 0, dir, 0);
        if (wakeEstado != null) wakeEstado.setPadding(0, 0, dir, 0);
        if (proximoAviso != null) proximoAviso.setPadding(0, 0, dir, 0);
        if (ultimoOuvido != null) ultimoOuvido.setPadding(0, 0, dir, 0);
    }

    private void alternarPresenca() {
        if (PresencaService.ligada(this)) {
            PresencaService.enviar(this, PresencaService.ACAO_DESLIGAR);
            aviso("Presença desligada. A câmera não vigia mais.");
        } else {
            PresencaService.enviar(this, PresencaService.ACAO_LIGAR);
            aviso("Presença ligada: a câmera vigia movimento sem gravar nada. "
                    + "Segure na linha da câmera p/ ligar/desligar o modo vigia "
                    + "(avisa no interfone se algo se mexer).");
        }
    }

    private void alternarVigia() {
        PresencaService.enviar(this, PresencaService.ACAO_VIGIA);
        aviso("Modo vigia " + (PresencaService.vigia(this)
                ? "desligado." : "ligado: movimento avisa na página do interfone."));
    }

    private void atualizarPresenca() {
        if (presencaEstado == null) return;
        if (!PresencaService.ligada(this)) {
            presencaEstado.setText("Presença desligada (toque p/ a câmera vigiar movimento, sem gravar)");
            presencaEstado.setTextColor(CINZA);
            return;
        }
        String ultima = PresencaService.ultimaPresencaMs > 0
                ? new SimpleDateFormat("HH:mm", Locale.getDefault())
                        .format(new Date(PresencaService.ultimaPresencaMs))
                : "—";
        presencaEstado.setText("\u25CF CÂMERA presença " + PresencaService.estado
                + " · última presença " + ultima
                + " · vigia " + (PresencaService.vigia(this) ? "LIGADO" : "desligado")
                + " (toque desliga, segure vigia)");
        presencaEstado.setTextColor(VERMELHO);
    }

    private void atualizarPomodoro() {
        if (pomoEstado == null) return;
        if (!Pomodoro.ativo(this)) {
            pomoEstado.setText("");
            pomoEstado.setVisibility(View.GONE);
            return;
        }
        pomoEstado.setVisibility(View.VISIBLE);
        pomoEstado.setText("\uD83C\uDF45 Pomodoro " + Pomodoro.rotuloFase(Pomodoro.fase(this))
                + " " + Pomodoro.mmss(Pomodoro.restanteMs(this))
                + (Pomodoro.pausado(this) ? " (pausado)" : "")
                + " · ciclo " + Pomodoro.cicloAtual(this) + " (toque p/ abrir)");
        pomoEstado.setTextColor(MainActivity.VERMELHO);
    }

    private void atualizarSair() {
        if (sairEstado == null) return;
        String linha = Sair.linhaInicial(this);
        sairEstado.setText(linha);
        sairEstado.setVisibility(linha.isEmpty() ? View.GONE : View.VISIBLE);
        sairEstado.setTextColor(VERMELHO);
    }

    /** Modo noturno: apaga/acorda conforme horario, toque e presenca. */
    private void atualizarNoturno() {
        if (noturnoEstado != null)
            noturnoEstado.setText(Noturno.linhaInicial(this));
        boolean deve = Noturno.deveApagar(this);
        // presenca (se ligada): movimento acorda por 5 min
        if (deve && Noturno.ativo && PresencaService.ligada(this)
                && PresencaService.ultimaPresencaMs > noturnoDesde + 5000
                && System.currentTimeMillis()
                        - PresencaService.ultimaPresencaMs < 15000) {
            Noturno.acordar(this, "presenca", 5);
            deve = Noturno.deveApagar(this);
        }
        if (deve && !Noturno.ativo) {
            Noturno.ativo = true;
            Brilho.noturnoAtivo = true;
            noturnoDesde = System.currentTimeMillis();
            relogioMinimoAte = 0;
            overlayNoturno.setVisibility(View.VISIBLE);
            relogioMinimo.setVisibility(View.GONE);
            Brilho.aplicarSistema(this, 0f);
            android.util.Log.i(Noturno.TAG, "tela apagada ("
                    + (Noturno.manual ? "manual" : "horario") + ")");
        } else if (!deve && Noturno.ativo) {
            Noturno.ativo = false;
            Brilho.noturnoAtivo = false;
            overlayNoturno.setVisibility(View.GONE);
            Brilho.aplicarSistema(this,
                    Brilho.nivelAtual * Brilho.fatorPresenca);
            android.util.Log.i(Noturno.TAG, "tela acesa");
        }
        if (Noturno.ativo) {
            boolean mostrarRelogio = System.currentTimeMillis() < relogioMinimoAte;
            relogioMinimo.setVisibility(mostrarRelogio ? View.VISIBLE : View.GONE);
            if (mostrarRelogio) relogioMinimo.setText(
                    new SimpleDateFormat("HH:mm", Locale.getDefault())
                            .format(new Date()));
        }
    }

    private void toqueNoturno() {
        long agora = System.currentTimeMillis();
        if (Noturno.relogioMinimo(this) && agora >= relogioMinimoAte) {
            relogioMinimoAte = agora + 20000;
            android.util.Log.i(Noturno.TAG, "toque: relogio minimo 20s");
            atualizarNoturno();
        } else {
            relogioMinimoAte = 0;
            Noturno.acordar(this, "toque", 15);
            atualizarNoturno();
        }
    }

    private void aviso(String msg) {
        new AlertDialog.Builder(this).setMessage(msg)
                .setPositiveButton("OK", null).show();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("ultron", MODE_PRIVATE);
    }

    private void configurarPc() {
        EditText campo = new EditText(this);
        campo.setHint("http://192.168.1.10:8790");
        campo.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        campo.setText(prefs().getString("pc_url", ""));
        CheckBox pcOuve = new CheckBox(this);
        pcOuve.setText("PC ouve junto (openWakeWord \"Ultron\"; mic vai só "
                + "pro PC na rede de casa, clipes de detecção ficam no PC)");
        pcOuve.setChecked(prefs().getBoolean("wake_pc", false));
        // chave Gemini (item 14): digitada uma vez aqui, fica so nesta
        // Echo, nunca em log; campo vazio mantem a atual.
        EditText campoChave = new EditText(this);
        boolean temChave = CerebroGemini.temChave(this);
        campoChave.setHint(temChave
                ? "Chave Gemini configurada (vazio = manter)"
                : "Chave Gemini (cole aqui uma vez)");
        campoChave.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CheckBox apagarChave = new CheckBox(this);
        apagarChave.setText("Apagar a chave Gemini desta Echo");
        apagarChave.setVisibility(temChave ? View.VISIBLE : View.GONE);
        LinearLayout caixa = new LinearLayout(this);
        caixa.setOrientation(LinearLayout.VERTICAL);
        caixa.addView(campo);
        caixa.addView(pcOuve);
        caixa.addView(campoChave);
        caixa.addView(apagarChave);
        new AlertDialog.Builder(this)
                .setTitle("PC e cérebro Gemini")
                .setView(caixa)
                .setPositiveButton("Salvar", (d, w) -> {
                    SharedPreferences.Editor ed = prefs().edit()
                            .putString("pc_url",
                            campo.getText().toString().trim().replaceAll("/$", ""))
                            .putBoolean("wake_pc", pcOuve.isChecked());
                    String novaChave = campoChave.getText().toString().trim();
                    if (apagarChave.isChecked()) ed.remove("gemini_chave");
                    else if (!novaChave.isEmpty())
                        ed.putString("gemini_chave", novaChave);
                    ed.apply();
                    verificarPc();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void tique() {
        Date agora = new Date();
        relogio.setText(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(agora));
        String d = new SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy",
                new Locale("pt", "BR")).format(agora);
        data.setText(d.substring(0, 1).toUpperCase() + d.substring(1));
        // brilho segue a luz do quarto (sensor ALS), nao o relogio;
        // janela inteira no mesmo nivel: capa e resto juntos, sem alpha
        Brilho.aplicarJanela(this); // valores no logcat (UltronBrilho)
        atualizarWake();
        atualizarProximoAviso();
        atualizarAlbum();
        atualizarPresenca();
        atualizarPomodoro();
        atualizarSair();
        atualizarNoturno();
        TelaContextual.tique(this); // itens 21/26/42
        if (ultimoOuvido != null) {
            String u = WakeService.ultimoTexto;
            String mic = WakeService.nivelMicDb <= -90 ? ""
                    : " · mic " + Math.round(WakeService.nivelMicDb) + " dB";
            ultimoOuvido.setText((u == null || u.isEmpty()
                    ? "Última coisa ouvida: —"
                    : "Última coisa ouvida: \"" + u + "\"") + mic);
        }
        handler.postDelayed(this::tique, 1000);
    }

    /** Codigo WMO do Open-Meteo -> icone + como esta o tempo la fora. */
    static String condicaoTempo(int codigo, boolean dia) {
        switch (codigo) {
            case 0: return dia ? "☀️ Sol" : "🌙 Noite limpa";
            case 1: return dia ? "🌤️ Quase limpo" : "🌙 Quase limpo";
            case 2: return dia ? "⛅ Parcialmente nublado" : "☁️ Parcialmente nublado";
            case 3: return "☁️ Nublado";
            case 45: case 48: return "🌫️ Neblina";
            case 51: case 53: case 55: return "🌦️ Garoa";
            case 56: case 57: return "🌦️ Garoa gelada";
            case 61: case 63: return "🌧️ Chuva";
            case 65: return "🌧️ Chuva forte";
            case 66: case 67: return "🌧️ Chuva gelada";
            case 71: case 73: case 75: case 77: return "❄️ Neve";
            case 80: case 81: return "🌦️ Pancadas de chuva";
            case 82: return "🌧️ Pancadas fortes";
            case 85: case 86: return "❄️ Pancadas de neve";
            case 95: return "⛈️ Trovoada";
            case 96: case 99: return "⛈️ Trovoada com granizo";
            default: return dia ? "🌤️ Tempo firme" : "🌙 Noite";
        }
    }

    private void buscarClima() {
        rede.execute(() -> {
            String resultado;
            try {
                // Penha Circular, Rio de Janeiro
                String url = "https://api.open-meteo.com/v1/forecast?latitude=-22.841"
                        + "&longitude=-43.277&current=temperature_2m,"
                        + "apparent_temperature,weather_code,is_day"
                        + "&timezone=America%2FSao_Paulo";
                JSONObject atual = new JSONObject(baixar(url)).getJSONObject("current");
                resultado = String.format(new Locale("pt", "BR"),
                        "Penha: %.1f°C (sensação %.1f°C)  %s",
                        atual.getDouble("temperature_2m"),
                        atual.getDouble("apparent_temperature"),
                        condicaoTempo(atual.getInt("weather_code"),
                                atual.optInt("is_day", 1) == 1))
                        + (Clima5.alertaCache(this).isEmpty() ? ""
                                : "  " + Clima5.alertaCache(this)); // item 42
            } catch (Exception e) {
                resultado = "Clima indisponível (sem internet?)";
            }
            final String r = resultado;
            handler.post(() -> clima.setText(r));
        });
        handler.postDelayed(this::buscarClima, 15 * 60 * 1000L);
    }

    private void verificarPc() {
        String pc = prefs().getString("pc_url", "");
        if (pc.isEmpty()) return; // sem PC: Echo segue autonoma
        rede.execute(() -> {
            boolean online;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(pc + "/api/config").openConnection();
                c.setConnectTimeout(3000);
                c.setReadTimeout(3000);
                online = c.getResponseCode() == 200;
                c.disconnect();
                if (online) buscarAvisosDoPc(pc);
            } catch (Exception e) {
                online = false;
            }
            android.util.Log.i("UltronPc", online
                    ? "PC conectado (" + pc + ")" : "PC desligado");
        });
        handler.postDelayed(this::verificarPc, 15000);
    }

    private void atualizarProximoAviso() {
        if (proximoAviso == null) return;
        java.util.List<Avisos.Aviso> lista = Avisos.listar(this);
        if (lista.isEmpty()) {
            proximoAviso.setText("Sem avisos (toque p/ criar timer/alarme)");
            return;
        }
        Avisos.Aviso a = lista.get(0);
        String quando = new SimpleDateFormat("EEE HH:mm", new Locale("pt", "BR"))
                .format(new Date(a.quando));
        proximoAviso.setText("\u23F0 Próximo aviso: " + quando + " — " + a.texto);
    }

    /** Avisos enviados do PC (POST /api/aviso): busca e agenda/dispara aqui. */
    private void buscarAvisosDoPc(String pc) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(baixar(pc + "/api/avisos/pendentes"));
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.getJSONObject(i);
                String texto = o.optString("texto", "Aviso do PC");
                long quando = o.optLong("quando", 0);
                if (quando <= 0) quando = System.currentTimeMillis()
                        + o.optLong("em_segundos", 0) * 1000L;
                Avisos.criar(this, texto, Math.max(quando, System.currentTimeMillis() + 1000),
                        o.optString("tipo", "aviso-pc"), 0);
            }
        } catch (Exception e) {
            // PC sem a rota ou fora do ar: silencioso, locais seguem
        }
    }

    static String baixar(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            String linha;
            while ((linha = br.readLine()) != null) sb.append(linha);
        }
        return sb.toString();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        aplicarIntent(i);
        verificarPc();
    }

    private void aplicarIntent(Intent i) {
        if (i == null) return;
        if (i.getBooleanExtra("simula_midia", false)) {
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(
                    300, 300, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(b);
            cv.drawColor(VERMELHO);
            android.graphics.Paint tinta = new android.graphics.Paint();
            tinta.setColor(Color.WHITE); tinta.setTextSize(120);
            tinta.setTextAlign(android.graphics.Paint.Align.CENTER);
            cv.drawText("\u266B", 150, 190, tinta);
            MidiaListener.capa = b;
            MidiaListener.titulo = "Musica de teste";
            MidiaListener.artista = "Artista de teste";
            MidiaListener.pacote = "simulacao";
            MidiaListener.tocando = true;
            // controle ficticio so p/ caixa aparecer no teste
            MidiaListener.controle = null;
            handler.postDelayed(() -> {
                if (caixaAlbum != null) {
                    caixaAlbum.setVisibility(View.VISIBLE);
                    capaAlbum.setImageBitmap(b);
                    tituloMusica.setText(MidiaListener.titulo);
                    artistaMusica.setText(MidiaListener.artista);
                    capaAtual = "simulacao";
                }
            }, 500);
        }
        String overlayWav = i.getStringExtra("overlay_teste_wav");
        if (overlayWav != null) OverlayVozService.testarArquivo(this, overlayWav);
        String ttsTeste = i.getStringExtra("tts_teste");
        if (ttsTeste != null) {
            new Thread(() -> {
                boolean ok = TtsLocal.falar(this, ttsTeste);
                android.util.Log.i("UltronTtsLocal", "tts_teste ok=" + ok);
            }).start();
        }
        String pres = i.getStringExtra("presenca");
        if ("ligar".equals(pres)) PresencaService.enviar(this, PresencaService.ACAO_LIGAR);
        else if ("desligar".equals(pres)) PresencaService.enviar(this, PresencaService.ACAO_DESLIGAR);
        else if ("vigia".equals(pres)) PresencaService.enviar(this, PresencaService.ACAO_VIGIA);
        else if ("simula".equals(pres)) PresencaService.enviar(this, PresencaService.ACAO_SIMULA);
        // hora de sair: configuracao/teste via intent (ADB)
        if (i.hasExtra("sair_destino")) {
            SharedPreferences.Editor e = prefs().edit();
            e.putString("sair_destino", i.getStringExtra("sair_destino"));
            if (i.hasExtra("sair_chegada_min"))
                e.putInt("sair_chegada_min", i.getIntExtra("sair_chegada_min", 480));
            if (i.hasExtra("sair_margem_min"))
                e.putInt("sair_margem_min", i.getIntExtra("sair_margem_min", 15));
            if (i.hasExtra("sair_meio"))
                e.putString("sair_meio", i.getStringExtra("sair_meio"));
            if (i.hasExtra("sair_dias"))
                e.putInt("sair_dias", i.getIntExtra("sair_dias", 31));
            e.putBoolean("sair_ativo", i.getBooleanExtra("sair_ativo", true));
            e.apply();
            Sair.atualizarRota(this, new Sair.Pronto() {
                public void ok(String r) { }
                public void erro(String m) { }
            });
        }
        if (i.hasExtra("sair_forcar_aviso_seg")) {
            Sair.forcarAvisoTeste(this, i.getIntExtra("sair_forcar_aviso_seg", 20));
        }
        if (i.getBooleanExtra("sair_desativar", false)) {
            prefs().edit().putBoolean("sair_ativo", false).apply();
            Sair.agendar(this);
        }
        // restauracao de prefs via ADB (migracao de assinatura / suporte)
        if (i.hasExtra("pref_rosto_modelo") || i.hasExtra("pref_wake_pc")
                || i.hasExtra("pref_wake_ligado") || i.hasExtra("pref_marcador")) {
            SharedPreferences.Editor e = prefs().edit();
            if (i.hasExtra("pref_rosto_modelo"))
                e.putString("rosto_modelo", i.getStringExtra("pref_rosto_modelo"));
            if (i.hasExtra("pref_wake_pc"))
                e.putBoolean("wake_pc", i.getBooleanExtra("pref_wake_pc", false));
            if (i.hasExtra("pref_wake_ligado"))
                e.putBoolean("wake_ligado", i.getBooleanExtra("pref_wake_ligado", true));
            if (i.hasExtra("pref_marcador"))
                e.putString("marcador_update", i.getStringExtra("pref_marcador"));
            e.apply();
        }
        // item 17: teste/suporte via ADB, sem som
        if (i.hasExtra("pref_pc_mac") || i.hasExtra("pref_pc_token")) {
            SharedPreferences.Editor e = prefs().edit();
            if (i.hasExtra("pref_pc_mac"))
                e.putString("pc_mac", i.getStringExtra("pref_pc_mac"));
            if (i.hasExtra("pref_pc_token"))
                e.putString("pc_token", i.getStringExtra("pref_pc_token"));
            e.apply();
        }
        String pcAcao = i.getStringExtra("pc_acao");
        if ("ligar".equals(pcAcao) || "desligar".equals(pcAcao)
                || "cancelar".equals(pcAcao)) {
            int atrasoSeg = Math.max(0, i.getIntExtra("pc_atraso_seg", 0));
            new Thread(() -> {
                try { Thread.sleep(atrasoSeg * 1000L); }
                catch (InterruptedException ignored) { }
                String r = "ligar".equals(pcAcao) ? PcControl.ligar(this)
                        : PcControl.desligar(this, "cancelar".equals(pcAcao));
                android.util.Log.i("UltronPc", "pc_acao=" + pcAcao
                        + " atraso=" + atrasoSeg + "s -> " + r);
            }).start();
        }
        // item 19: teste/suporte via ADB
        String noturno = i.getStringExtra("noturno");
        if ("apagar".equals(noturno)) Noturno.apagarAgora();
        else if ("acordar".equals(noturno))
            Noturno.acordar(this, "adb", 15);
        else if ("config".equals(noturno))
            startActivity(new Intent(this, NoturnoActivity.class));
        String pc = i.getStringExtra("pc_url");
        if (pc != null && !pc.isEmpty()) {
            prefs().edit().putString("pc_url", pc.replaceAll("/$", "")).apply();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        imersivo(this);
        // voltou p/ tela inicial: retoma a escuta se estava pausada
        if (WakeService.ligado(this) && "pausado".equals(WakeService.estado)) {
            startService(new Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_RETOMAR));
        }
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        Screensaver.registrarAtividade(); // item 26
        return super.dispatchTouchEvent(ev);
    }

    @Override public void onBackPressed() {
        // Launcher: voltar nao sai da tela inicial.
    }
}
