package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Item 20: coleta guiada de amostras reais p/ retreinar o wake word.
 * Grava SO quando ele toca GRAVAR (consentimento por clipe), WAV 16kHz
 * mono guardado na Echo e enviado ao PC (rede local) se ele estiver
 * ligado. Nada sai da rede de casa. Apagar ultima/tudo na tela.
 */
public class TreinarActivity extends Activity {
    private static final String TAG = "UltronTreinar";
    private static final int TAXA = 16000;
    // roteiro: rotulo, frase mostrada, segundos
    private static final String[][] ROTEIRO = {
            {"ultron", "Ultron", "2"}, {"ultron", "Ultron", "2"},
            {"ultron", "Ei, Ultron", "2"}, {"ultron", "Ultron, acorda", "3"},
            {"ultron", "Ultron", "2"}, {"ultron", "Ô Ultron", "2"},
            {"ultron", "Ultron, que horas são?", "3"}, {"ultron", "Ultron", "2"},
            {"ultron", "Ultron, me escuta", "3"}, {"ultron", "Ultron", "2"},
            {"alexa", "Alexa", "2"}, {"alexa", "Alexa", "2"},
            {"alexa", "Ei, Alexa", "2"}, {"alexa", "Alexa", "2"},
            {"negativo", "o outro dia eu fui na padaria", "3"},
            {"negativo", "isso é ultra rápido", "3"},
            {"negativo", "ele sentou no trono", "3"},
            {"negativo", "bom dia, tudo bem?", "3"},
            {"negativo", "acende a luz do quarto", "3"},
            {"negativo", "o gato subiu no telhado", "3"},
            {"negativo", "vou jogar um pouco agora", "3"},
            {"negativo", "que horas são agora?", "3"},
            {"negativo", "(silêncio / som do quarto, sem falar)", "4"},
            {"negativo", "(TV ou conversa ao fundo, se tiver)", "5"},
    };
    private TextView frase, progresso, estado, contagens;
    private Button gravar;
    private int indice;
    private volatile boolean gravando;
    private File ultima;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.imersivo(this);
        indice = WakeService.prefs(this).getInt("treinar_indice", 0)
                % ROTEIRO.length;
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);
        raiz.setPadding(64, 12, 64, 12);

        raiz.addView(texto("🎙 TREINAR ULTRON", 34,
                MainActivity.VERMELHO, true));
        raiz.addView(texto("Sua voz real melhora o wake word. Só grava "
                + "quando você toca GRAVAR. Clipe fica na Echo e vai "
                + "pro PC na rede de casa — nada sai daqui. Dá pra "
                + "apagar a última ou tudo.", 22, Color.WHITE, false));
        progresso = texto("", 24, MainActivity.CINZA, false);
        raiz.addView(progresso);
        frase = texto("", 54, Color.WHITE, true);
        frase.setGravity(Gravity.CENTER);
        raiz.addView(frase, new LinearLayout.LayoutParams(-1, 0, 1f));
        estado = texto("", 24, Color.parseColor("#FFB300"), false);
        estado.setGravity(Gravity.CENTER);
        raiz.addView(estado);
        contagens = texto("", 22, MainActivity.CINZA, false);
        contagens.setGravity(Gravity.CENTER);
        raiz.addView(contagens);

        LinearLayout linha1 = new LinearLayout(this);
        gravar = botao("● GRAVAR");
        gravar.setOnClickListener(v -> gravarAtual());
        linha1.addView(gravar, new LinearLayout.LayoutParams(0, 84, 2f));
        Button pular = botao("PULAR ›");
        pular.setOnClickListener(v -> avancar());
        linha1.addView(pular, new LinearLayout.LayoutParams(0, 84, 1f));
        raiz.addView(linha1);

        LinearLayout linha2 = new LinearLayout(this);
        Button apagarUltima = botao("APAGAR ÚLTIMA");
        apagarUltima.setOnClickListener(v -> apagarUltima());
        linha2.addView(apagarUltima,
                new LinearLayout.LayoutParams(0, 64, 1f));
        Button apagarTudo = botao("APAGAR TUDO");
        apagarTudo.setOnClickListener(v -> apagarTudo());
        linha2.addView(apagarTudo, new LinearLayout.LayoutParams(0, 64, 1f));
        Button enviar = botao("ENVIAR P/ PC");
        enviar.setOnClickListener(v -> enviarPendentes());
        linha2.addView(enviar, new LinearLayout.LayoutParams(0, 64, 1f));
        Button voltar = botao("< INÍCIO");
        voltar.setOnClickListener(v -> finish());
        linha2.addView(voltar, new LinearLayout.LayoutParams(0, 64, 1f));
        raiz.addView(linha2);

        setContentView(raiz);
        if (WakeService.ligado(this)) {
            startService(new Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_PAUSAR));
        }
        mostrar();
    }

    @Override protected void onDestroy() {
        if (WakeService.ligado(this)) {
            startService(new Intent(this, WakeService.class)
                    .setAction(WakeService.ACAO_RETOMAR));
        }
        super.onDestroy();
    }

    private File pasta(String rotulo) {
        File base = getExternalFilesDir(null);
        if (base == null) base = getFilesDir();
        File p = new File(new File(base, "wake-amostras"), rotulo);
        if (!p.exists()) p.mkdirs();
        return p;
    }

    private int contar(String rotulo) {
        String[] n = pasta(rotulo).list((d, nome) -> nome.endsWith(".wav"));
        return n == null ? 0 : n.length;
    }

    private void mostrar() {
        String[] passo = ROTEIRO[indice];
        progresso.setText("Passo " + (indice + 1) + "/" + ROTEIRO.length
                + " · " + passo[0] + " · fale depois do toque, "
                + passo[2] + "s de gravação");
        frase.setText("“" + passo[1] + "”");
        contagens.setText("Guardadas na Echo: Ultron " + contar("ultron")
                + " · Alexa " + contar("alexa")
                + " · negativas " + contar("negativo")
                + "  (meta: 10 / 4 / 10)");
    }

    private void avancar() {
        indice = (indice + 1) % ROTEIRO.length;
        WakeService.prefs(this).edit().putInt("treinar_indice", indice).apply();
        mostrar();
    }

    private void gravarAtual() {
        if (gravando) return;
        gravando = true;
        gravar.setEnabled(false);
        final String[] passo = ROTEIRO[indice];
        final int segundos = Integer.parseInt(passo[2]);
        estado.setText("● GRAVANDO… fale agora");
        new Thread(() -> {
            File destino = null;
            try {
                int min = AudioRecord.getMinBufferSize(TAXA,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                AudioRecord rec = new AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION, TAXA,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min, TAXA));
                int total = TAXA * segundos;
                short[] pcm = new short[total];
                rec.startRecording();
                int lidos = 0;
                while (lidos < total) {
                    int n = rec.read(pcm, lidos, total - lidos);
                    if (n <= 0) break;
                    lidos += n;
                }
                rec.stop();
                rec.release();
                String nome = passo[0] + "-" + new SimpleDateFormat(
                        "yyyyMMdd-HHmmss", Locale.US).format(new Date())
                        + ".wav";
                destino = new File(pasta(passo[0]), nome);
                escreverWav(destino, pcm, lidos);
                ultima = destino;
                Log.i(TAG, "amostra " + passo[0] + " " + nome
                        + " amostras=" + lidos);
                final File pronto = destino;
                runOnUiThread(() -> {
                    estado.setText("✓ Guardada. Enviando pro PC…");
                    enviarUm(pronto, passo[0]);
                    avancar();
                });
            } catch (Exception e) {
                Log.w(TAG, "gravar falhou: " + e);
                runOnUiThread(() -> estado.setText(
                        "Falhou gravar: " + e.getMessage()));
            } finally {
                gravando = false;
                runOnUiThread(() -> gravar.setEnabled(true));
            }
        }).start();
    }

    private void escreverWav(File destino, short[] pcm, int n)
            throws Exception {
        try (FileOutputStream out = new FileOutputStream(destino)) {
            int bytes = n * 2;
            out.write("RIFF".getBytes("US-ASCII"));
            inteiroLE(out, 36 + bytes);
            out.write("WAVEfmt ".getBytes("US-ASCII"));
            inteiroLE(out, 16);
            curtoLE(out, 1); curtoLE(out, 1);
            inteiroLE(out, TAXA); inteiroLE(out, TAXA * 2);
            curtoLE(out, 2); curtoLE(out, 16);
            out.write("data".getBytes("US-ASCII"));
            inteiroLE(out, bytes);
            byte[] buf = new byte[8192];
            int pos = 0;
            while (pos < n) {
                int bloco = Math.min(buf.length / 2, n - pos);
                for (int i = 0; i < bloco; i++) {
                    buf[2 * i] = (byte) (pcm[pos + i] & 0xff);
                    buf[2 * i + 1] = (byte) ((pcm[pos + i] >> 8) & 0xff);
                }
                out.write(buf, 0, bloco * 2);
                pos += bloco;
            }
        }
    }

    private void inteiroLE(OutputStream out, int v) throws Exception {
        out.write(v & 0xff); out.write((v >> 8) & 0xff);
        out.write((v >> 16) & 0xff); out.write((v >> 24) & 0xff);
    }

    private void curtoLE(OutputStream out, int v) throws Exception {
        out.write(v & 0xff); out.write((v >> 8) & 0xff);
    }

    /** Envia um clipe ao servidor do PC; sem PC, fica guardado nela. */
    private void enviarUm(File arquivo, String rotulo) {
        new Thread(() -> {
            boolean ok = postAmostra(arquivo, rotulo);
            runOnUiThread(() -> {
                estado.setText(ok ? "✓ Guardada e enviada pro PC."
                        : "✓ Guardada na Echo (PC fora — ENVIAR P/ PC "
                                + "quando ele ligar).");
                mostrar();
            });
        }).start();
    }

    private boolean postAmostra(File arquivo, String rotulo) {
        String pc = WakeService.prefs(this).getString("pc_url", "");
        if (pc == null || pc.isEmpty()) return false;
        try {
            URL url = new URL(pc + "/api/wake/amostra?rotulo=" + rotulo
                    + "&nome=" + arquivo.getName());
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(5000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "audio/wav");
            try (FileInputStream in = new FileInputStream(arquivo);
                 OutputStream out = c.getOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            int codigo = c.getResponseCode();
            Log.i(TAG, "enviar " + arquivo.getName() + " -> " + codigo);
            return codigo == 200;
        } catch (Exception e) {
            Log.w(TAG, "enviar falhou: " + e);
            return false;
        }
    }

    private void enviarPendentes() {
        estado.setText("Enviando todas pro PC…");
        new Thread(() -> {
            int ok = 0, total = 0;
            for (String rotulo : new String[]{"ultron", "alexa", "negativo"}) {
                File[] arquivos = pasta(rotulo)
                        .listFiles((d, n) -> n.endsWith(".wav"));
                if (arquivos == null) continue;
                Arrays.sort(arquivos);
                for (File a : arquivos) {
                    total++;
                    if (postAmostra(a, rotulo)) ok++;
                }
            }
            final int fOk = ok, fTotal = total;
            runOnUiThread(() -> estado.setText(fTotal == 0
                    ? "Nenhuma amostra guardada ainda."
                    : "Enviadas " + fOk + "/" + fTotal
                            + " pro PC (cópia segue na Echo)."));
        }).start();
    }

    private void apagarUltima() {
        if (ultima != null && ultima.exists() && ultima.delete()) {
            estado.setText("Última apagada da Echo (se já foi pro PC, "
                    + "apaga lá na pasta wake-amostras).");
            ultima = null;
        } else {
            estado.setText("Nenhuma última nesta sessão pra apagar.");
        }
        mostrar();
    }

    private void apagarTudo() {
        int apagadas = 0;
        for (String rotulo : new String[]{"ultron", "alexa", "negativo"}) {
            File[] arquivos = pasta(rotulo).listFiles();
            if (arquivos == null) continue;
            for (File a : arquivos) if (a.delete()) apagadas++;
        }
        ultima = null;
        estado.setText(apagadas + " amostras apagadas da Echo. "
                + "Cópias no PC: pasta wake-amostras, apagar lá também.");
        mostrar();
    }

    private TextView texto(String s, int sp, int cor, boolean negrito) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(cor);
        if (negrito) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 4, 0, 4);
        return t;
    }

    private Button botao(String s) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setTextSize(24);
        btn.setTextColor(Color.WHITE);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(MainActivity.fundoBotao());
        btn.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 64);
        lp.setMargins(6, 6, 6, 0);
        btn.setLayoutParams(lp);
        return btn;
    }
}
