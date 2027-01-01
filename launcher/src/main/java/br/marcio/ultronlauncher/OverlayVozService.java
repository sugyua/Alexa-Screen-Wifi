package br.marcio.ultronlauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.util.Locale;

/** Overlay de voz: bolinha IA + transcricao, sobre qualquer tela
 *  (inclusive spacedesk/4a tela). Wake ou toque na bolinha ativa. */
public class OverlayVozService extends Service {
    static final String TAG = "UltronOverlay";
    static final String ACAO_ATIVAR = "br.marcio.ultronlauncher.OVERLAY_ATIVAR";
    static final String ACAO_TESTE = "br.marcio.ultronlauncher.OVERLAY_TESTE";
    enum Estado { REPOUSO, OUVINDO, PENSANDO, OK, ERRO }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Bolinha bolinha;
    private TextView legenda;
    private WindowManager.LayoutParams lpBola, lpLegenda;
    private volatile Estado estado = Estado.REPOUSO;
    private volatile boolean ouvindo = false;
    private Model modelo;

    static boolean podeSobrepor(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }
    static void iniciar(Context c) {
        if (!podeSobrepor(c)) return;
        try { c.startService(new Intent(c, OverlayVozService.class)); }
        catch (Exception e) { Log.w(TAG, "iniciar", e); }
    }
    static void ativar(Context c) {
        if (!podeSobrepor(c)) return;
        try { c.startService(new Intent(c, OverlayVozService.class).setAction(ACAO_ATIVAR)); }
        catch (Exception e) { Log.w(TAG, "ativar", e); }
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("overlay", "Overlay Ultron",
                NotificationManager.IMPORTANCE_MIN));
        startForeground(77, new Notification.Builder(this, "overlay")
                .setContentTitle("Ultron").setContentText("Bolinha de voz")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).build());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        bolinha = new Bolinha(this);
        bolinha.setOnClickListener(v -> { if (!ouvindo) ativarEscuta(); });
        legenda = new TextView(this);
        legenda.setTextColor(Color.WHITE); legenda.setTextSize(22);
        legenda.setGravity(Gravity.CENTER); legenda.setPadding(28, 16, 28, 16);
        GradientDrawable fundo = new GradientDrawable();
        fundo.setColor(0xE6111111); fundo.setCornerRadius(28);
        fundo.setStroke(2, 0xFFFF2222); legenda.setBackground(fundo);
        int tipo = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        lpBola = new WindowManager.LayoutParams(64, 64, tipo, flags, PixelFormat.TRANSLUCENT);
        lpBola.gravity = Gravity.TOP | Gravity.END; lpBola.x = 18; lpBola.y = 18;
        lpLegenda = new WindowManager.LayoutParams(920,
                WindowManager.LayoutParams.WRAP_CONTENT, tipo, flags, PixelFormat.TRANSLUCENT);
        lpLegenda.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; lpLegenda.y = 26;
        try {
            wm.addView(bolinha, lpBola);
            legenda.setVisibility(View.GONE);
            wm.addView(legenda, lpLegenda);
        } catch (Exception e) { Log.e(TAG, "addView", e); }
        Log.i(TAG, "overlay no ar");
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && ACAO_ATIVAR.equals(i.getAction()) && !ouvindo) ativarEscuta();
        if (i != null && ACAO_TESTE.equals(i.getAction())) {
            String t = i.getStringExtra("texto");
            mostrar(Estado.OUVINDO, t == null ? "ligar ar condicionado" : t);
            handler.postDelayed(() -> executar(t == null ? "ligar ar condicionado" : t), 900);
        }
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onDestroy() {
        ouvindo = false;
        try { wm.removeView(bolinha); wm.removeView(legenda); } catch (Exception ignored) {}
        if (modelo != null) modelo.close();
        super.onDestroy();
    }

    private void mostrar(Estado e, String texto) {
        handler.post(() -> {
            estado = e;
            boolean grande = e != Estado.REPOUSO;
            lpBola.width = lpBola.height = grande ? 150 : 64;
            lpBola.gravity = grande ? Gravity.TOP | Gravity.CENTER_HORIZONTAL
                    : Gravity.TOP | Gravity.END;
            lpBola.x = grande ? 0 : 18; lpBola.y = grande ? 22 : 18;
            try { wm.updateViewLayout(bolinha, lpBola); } catch (Exception ignored) {}
            legenda.setVisibility(grande ? View.VISIBLE : View.GONE);
            if (texto != null) legenda.setText(texto);
            bolinha.invalidate();
        });
    }
    private void recolher(long depoisMs) {
        handler.postDelayed(() -> {
            mostrar(Estado.REPOUSO, null);
            startService(new Intent(this, WakeService.class).setAction(WakeService.ACAO_RETOMAR));
        }, depoisMs);
    }

    private void ativarEscuta() {
        ouvindo = true;
        startService(new Intent(this, WakeService.class).setAction(WakeService.ACAO_PAUSAR));
        mostrar(Estado.OUVINDO, "Ouvindo… pode falar");
        new Thread(this::escutar, "overlay-voz").start();
    }

    private void escutar() {
        String texto = "";
        AudioRecord mic = null; Recognizer rec = null;
        try {
            Thread.sleep(350); // wake solta o mic
            if (modelo == null) {
                File pasta = new File(getFilesDir(), "vosk-model-small-pt-0.3");
                if (!new File(pasta, "final.mdl").exists())
                    throw new IllegalStateException("modelo de voz ainda nao baixado");
                modelo = new Model(pasta.getAbsolutePath());
            }
            rec = new Recognizer(modelo, 16000.0f);
            int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, 16000));
            mic.startRecording();
            byte[] buf = new byte[3200];
            long inicio = System.currentTimeMillis(), ultimaFala = inicio;
            boolean falou = false;
            while (System.currentTimeMillis() - inicio < 12000) {
                int n = mic.read(buf, 0, buf.length);
                if (n <= 0) continue;
                for (int k = 0; k + 1 < n; k += 2) { // ganho x6, mic baixo
                    int v = Math.max(-32768, Math.min(32767,
                            ((buf[k] & 0xff) | (buf[k + 1] << 8)) * 6));
                    buf[k] = (byte) (v & 0xff); buf[k + 1] = (byte) ((v >> 8) & 0xff);
                }
                if (rec.acceptWaveForm(buf, n)) {
                    String t = new JSONObject(rec.getResult()).optString("text", "").trim();
                    if (!t.isEmpty()) { texto = t; mostrar(Estado.OUVINDO, texto); break; }
                } else {
                    String p = new JSONObject(rec.getPartialResult()).optString("partial", "").trim();
                    if (!p.isEmpty()) {
                        falou = true; ultimaFala = System.currentTimeMillis();
                        texto = p; mostrar(Estado.OUVINDO, p);
                    }
                }
                if (falou && System.currentTimeMillis() - ultimaFala > 1400) break;
            }
        } catch (Exception e) {
            Log.e(TAG, "escutar", e);
            ouvindo = false;
            mostrar(Estado.ERRO, "✕ " + e.getMessage());
            recolher(3500); return;
        } finally {
            if (mic != null) { try { mic.stop(); } catch (Exception ignored) {} mic.release(); }
            if (rec != null) rec.close();
        }
        ouvindo = false;
        if (texto.trim().isEmpty()) {
            mostrar(Estado.ERRO, "✕ Nao ouvi nada");
            recolher(3000);
        } else executar(texto.trim());
    }

    private void executar(String texto) {
        mostrar(Estado.PENSANDO, texto);
        new Thread(() -> {
            String r;
            try {
                r = PcControl.comandoVoz(this, texto);
                if (r == null) r = LampadasTuya.comandoVoz(this, texto);
                if (r == null) r = ArLg.comandoVoz(this, texto);
                if (r == null) r = CerebroGemini.perguntar(this, texto);
            } catch (Exception e) { r = "Erro: " + e.getMessage(); }
            String baixo = (r == null ? "" : r).toLowerCase(Locale.ROOT);
            boolean erro = r == null || baixo.contains("erro") || baixo.contains("falha")
                    || baixo.contains("nao consegui") || baixo.contains("não consegui")
                    || baixo.contains("indispon") || baixo.contains("sem chave")
                    || baixo.contains("fora do wi");
            Log.i(TAG, "comando='" + texto + "' ok=" + !erro);
            mostrar(erro ? Estado.ERRO : Estado.OK,
                    texto + "\n" + (erro ? "✕ " : "✓ ") + (r == null ? "sem resposta" : r));
            recolher(4500);
        }, "overlay-executar").start();
    }

    private class Bolinha extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Bolinha(Context c) { super(c); }
        @Override protected void onDraw(Canvas cv) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - 4;
            long t = System.currentTimeMillis();
            if (estado == Estado.OUVINDO || estado == Estado.PENSANDO) {
                float pulso = 1f + 0.10f * (float) Math.sin(t / 180.0);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5);
                p.setColor(estado == Estado.OUVINDO ? 0xFFFF2222 : 0xFFFFB300);
                cv.drawCircle(cx, cy, r * pulso * 0.92f, p);
                postInvalidateDelayed(60);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(estado == Estado.OK ? 0xFF1DB954
                    : estado == Estado.ERRO ? 0xFFD32F2F : 0xFF161616);
            cv.drawCircle(cx, cy, r * 0.82f, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0xFFFF2222);
            cv.drawCircle(cx, cy, r * 0.82f, p);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            String simbolo = estado == Estado.OK ? "✓" : estado == Estado.ERRO ? "✕"
                    : estado == Estado.PENSANDO ? "…" : "◉";
            p.setTextSize(r * 0.95f);
            cv.drawText(simbolo, cx, cy + r * 0.34f, p);
        }
    }
}
