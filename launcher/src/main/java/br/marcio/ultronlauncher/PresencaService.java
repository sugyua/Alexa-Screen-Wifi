package br.marcio.ultronlauncher;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Log;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

/**
 * Presenca pela camera frontal, processada NA Echo e privada:
 * diferenca de quadros leve (320x240, grade 64x48, ~2 quadros/s),
 * nenhum video gravado, nenhuma imagem sai do aparelho.
 * Padrao DESLIGADO; so liga quando o Marcio ligar (privacidade).
 * Movimento e movimento: nao promete distinguir gato de pessoa.
 * Usos: brilho volta ao nivel do sensor de luz quando alguem entra,
 * escurece forte apos 5 min sem ninguem, registra ultima presenca e,
 * com o modo vigia ligado, avisa na pagina do interfone (rede de casa).
 */
public class PresencaService extends Service {
    static final String TAG = "UltronPresenca";
    static final String ACAO_LIGAR = "br.marcio.ultronlauncher.PRESENCA_LIGAR";
    static final String ACAO_DESLIGAR = "br.marcio.ultronlauncher.PRESENCA_DESLIGAR";
    static final String ACAO_VIGIA = "br.marcio.ultronlauncher.PRESENCA_VIGIA";
    static final String ACAO_SIMULA = "br.marcio.ultronlauncher.PRESENCA_SIMULA";

    static volatile boolean ativa = false;
    static volatile String estado = "desligada"; // desligada|ligando|vigiando|erro
    static volatile long ultimaPresencaMs = 0;
    static volatile double ultimoMovimentoPct = 0;
    static volatile long quadrosProcessados = 0;

    private static final long SEM_NINGUEM_MS = 5 * 60 * 1000L;
    private static final long VIGIA_COOLDOWN_MS = 5 * 60 * 1000L;
    private static final double LIMIAR_PCT = 2.0; // % da grade que mudou

    private HandlerThread fio;
    private Handler handler;
    private CameraDevice camera;
    private CameraCaptureSession sessao;
    private ImageReader leitor;
    private byte[] quadroAnterior;
    private int aquecimento = 0;
    private long ultimoQuadroMs = 0;
    private long ultimoLogMs = 0;
    private long ultimoAvisoVigiaMs = 0;
    private long ligadaEmMs = 0;

    static boolean ligada(Context c) {
        return prefs(c).getBoolean("presenca_ligada", false);
    }

    static boolean vigia(Context c) {
        return prefs(c).getBoolean("presenca_vigia", false);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", MODE_PRIVATE);
    }

    static void iniciarSeLigada(Context c) {
        if (!ligada(c)) return;
        Intent i = new Intent(c, PresencaService.class).setAction(ACAO_LIGAR);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    static void enviar(Context c, String acao) {
        Intent i = new Intent(c, PresencaService.class).setAction(acao);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String acao = intent == null ? ACAO_LIGAR : intent.getAction();
        if (ACAO_DESLIGAR.equals(acao)) {
            prefs(this).edit().putBoolean("presenca_ligada", false).apply();
            parar();
            return START_NOT_STICKY;
        }
        if (ACAO_VIGIA.equals(acao)) {
            boolean novo = !vigia(this);
            prefs(this).edit().putBoolean("presenca_vigia", novo).apply();
            Log.i(TAG, "modo vigia " + (novo ? "LIGADO" : "desligado"));
            if (!ativa) { stopSelf(); return START_NOT_STICKY; }
            return START_STICKY;
        }
        // LIGAR ou SIMULA (simula tambem garante ligada p/ teste)
        prefs(this).edit().putBoolean("presenca_ligada", true).apply();
        if (!ativa) comecar();
        if (ACAO_SIMULA.equals(acao)) {
            // movimento sintetico: prova o caminho presenca->brilho/vigia
            // sem depender de alguem passar na frente da camera
            registrarMovimento(99.0, true);
        }
        return START_STICKY;
    }

    private void comecar() {
        startForeground(9, notificacao());
        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            estado = "erro";
            Log.e(TAG, "sem permissao de camera");
            return;
        }
        ativa = true;
        estado = "ligando";
        ligadaEmMs = System.currentTimeMillis();
        ultimaPresencaMs = prefs(this).getLong("ultima_presenca", 0);
        fio = new HandlerThread("presenca");
        fio.start();
        handler = new Handler(fio.getLooper());
        handler.post(this::abrirCamera);
        Log.i(TAG, "presenca ligada (camera frontal, sem gravar nada)");
    }

    private void parar() {
        ativa = false;
        estado = "desligada";
        Brilho.fatorPresenca = 1f;
        Brilho.aplicarSistema(this, Brilho.nivelAtual);
        fecharCamera();
        if (fio != null) { fio.quitSafely(); fio = null; }
        stopForeground(true);
        stopSelf();
        Log.i(TAG, "presenca desligada");
    }

    @Override public void onDestroy() {
        ativa = false;
        Brilho.fatorPresenca = 1f;
        fecharCamera();
        if (fio != null) fio.quitSafely();
        super.onDestroy();
    }

    private Notification notificacao() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            nm.createNotificationChannel(new NotificationChannel(
                    "presenca", "Presenca pela camera",
                    NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent abrir = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "presenca")
                : new Notification.Builder(this);
        return b.setContentTitle("Ultron presenca")
                .setContentText("Camera vigiando movimento (sem gravar)")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentIntent(abrir)
                .setOngoing(true)
                .build();
    }

    private void abrirCamera() {
        try {
            CameraManager cm = getSystemService(CameraManager.class);
            String escolhida = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Integer lente = cc.get(CameraCharacteristics.LENS_FACING);
                if (lente != null && lente == CameraCharacteristics.LENS_FACING_FRONT) {
                    escolhida = id;
                    break;
                }
                if (escolhida == null) escolhida = id;
            }
            if (escolhida == null) {
                estado = "erro";
                Log.e(TAG, "nenhuma camera encontrada");
                return;
            }
            leitor = ImageReader.newInstance(320, 240,
                    ImageFormat.YUV_420_888, 2);
            leitor.setOnImageAvailableListener(this::aoChegarQuadro, handler);
            cm.openCamera(escolhida, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    camera = cam;
                    criarSessao();
                }
                @Override public void onDisconnected(CameraDevice cam) {
                    Log.w(TAG, "camera desconectou");
                    cam.close();
                }
                @Override public void onError(CameraDevice cam, int erro) {
                    estado = "erro";
                    Log.e(TAG, "erro ao abrir camera: " + erro);
                    cam.close();
                }
            }, handler);
        } catch (Exception e) {
            estado = "erro";
            Log.e(TAG, "falha abrindo camera", e);
        }
    }

    private void criarSessao() {
        try {
            camera.createCaptureSession(
                    Collections.singletonList(leitor.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            sessao = s;
                            try {
                                CaptureRequest.Builder pedido = camera
                                        .createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                pedido.addTarget(leitor.getSurface());
                                s.setRepeatingRequest(pedido.build(), null, handler);
                                estado = "vigiando";
                                Log.i(TAG, "camera aberta, vigiando movimento 320x240");
                            } catch (CameraAccessException e) {
                                estado = "erro";
                                Log.e(TAG, "falha no pedido de captura", e);
                            }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            estado = "erro";
                            Log.e(TAG, "sessao de captura recusada");
                        }
                    }, handler);
        } catch (Exception e) {
            estado = "erro";
            Log.e(TAG, "falha criando sessao", e);
        }
    }

    private void fecharCamera() {
        try { if (sessao != null) sessao.close(); } catch (Exception ignored) {}
        try { if (camera != null) camera.close(); } catch (Exception ignored) {}
        try { if (leitor != null) leitor.close(); } catch (Exception ignored) {}
        sessao = null; camera = null; leitor = null;
        quadroAnterior = null;
    }

    /** ~2 quadros/s: grade de luminancia 64x48, diferenca normalizada. */
    private void aoChegarQuadro(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null || !ativa) return;
            long agora = System.currentTimeMillis();
            if (agora - ultimoQuadroMs < 500) return;
            ultimoQuadroMs = agora;

            Image.Plane plano = img.getPlanes()[0];
            ByteBuffer buf = plano.getBuffer();
            int passoLinha = plano.getRowStride();
            int passoPixel = plano.getPixelStride();
            int w = img.getWidth(), h = img.getHeight();
            int gw = 64, gh = 48;
            byte[] grade = new byte[gw * gh];
            for (int y = 0; y < gh; y++) {
                int linha = (y * h / gh) * passoLinha;
                for (int x = 0; x < gw; x++) {
                    grade[y * gw + x] = buf.get(linha + (x * w / gw) * passoPixel);
                }
            }
            quadrosProcessados++;

            if (quadroAnterior != null && aquecimento >= 3) {
                // normaliza mudanca global de luz (acender/apagar lampada
                // nao e presenca): desconta a media da diferenca
                long soma = 0;
                for (int i = 0; i < grade.length; i++) {
                    soma += (grade[i] & 0xFF) - (quadroAnterior[i] & 0xFF);
                }
                double media = soma / (double) grade.length;
                int mudaram = 0;
                for (int i = 0; i < grade.length; i++) {
                    double d = ((grade[i] & 0xFF) - (quadroAnterior[i] & 0xFF)) - media;
                    if (Math.abs(d) > 18) mudaram++;
                }
                double pct = mudaram * 100.0 / grade.length;
                ultimoMovimentoPct = pct;
                if (agora - ultimoLogMs > 5000) {
                    ultimoLogMs = agora;
                    Log.i(TAG, String.format(Locale.US,
                            "quadro %d movimento=%.2f%% media_luz=%.1f",
                            quadrosProcessados, pct, media));
                }
                if (pct > LIMIAR_PCT) registrarMovimento(pct, false);
            } else {
                aquecimento++;
            }
            quadroAnterior = grade;
            atualizarBrilhoPorPresenca(agora);
        } catch (Exception e) {
            Log.w(TAG, "quadro ignorado", e);
        } finally {
            if (img != null) img.close();
        }
    }

    private void registrarMovimento(double pct, boolean simulado) {
        long agora = System.currentTimeMillis();
        boolean eraAusente = agora - Math.max(ultimaPresencaMs, ligadaEmMs)
                > SEM_NINGUEM_MS;
        ultimaPresencaMs = agora;
        prefs(this).edit().putLong("ultima_presenca", agora).apply();
        if (Brilho.fatorPresenca != 1f) {
            Brilho.fatorPresenca = 1f;
            Brilho.aplicarSistema(this, Brilho.nivelAtual);
        }
        Log.i(TAG, String.format(Locale.US,
                "MOVIMENTO %.1f%%%s ultima_presenca=%s",
                pct, simulado ? " (simulado)" : "",
                new SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        .format(new Date(agora))));
        if (vigia(this) && agora - ultimoAvisoVigiaMs > VIGIA_COOLDOWN_MS) {
            ultimoAvisoVigiaMs = agora;
            avisarVigia(eraAusente);
        }
    }

    /** Sem ninguem ha 5 min: escurece forte (fator sobre o brilho ALS). */
    private void atualizarBrilhoPorPresenca(long agora) {
        long referencia = Math.max(ultimaPresencaMs, ligadaEmMs);
        float alvo = (agora - referencia > SEM_NINGUEM_MS) ? 0.2f : 1f;
        if (Brilho.fatorPresenca != alvo) {
            Brilho.fatorPresenca = alvo;
            Brilho.aplicarSistema(this, Brilho.nivelAtual * alvo);
            Log.i(TAG, alvo < 1f
                    ? "sem ninguem ha 5 min: escurecendo forte"
                    : "presenca: brilho de volta ao sensor de luz");
        }
    }

    /** Aviso do vigia na pagina do interfone (so rede de casa). */
    private void avisarVigia(boolean eraAusente) {
        String pc = prefs(this).getString("pc_url", "");
        if (pc.isEmpty()) {
            Log.i(TAG, "vigia: movimento, mas PC nao configurado p/ avisar");
            return;
        }
        new Thread(() -> {
            try {
                String hora = new SimpleDateFormat("HH:mm",
                        Locale.getDefault()).format(new Date());
                JSONObject corpo = new JSONObject()
                        .put("de", "Vigia")
                        .put("texto", "Movimento detectado na frente da Echo as "
                                + hora + (eraAusente
                                ? " (estava sem ninguem antes)" : "")
                                + ". Pode ser o Nero ou o Fred.");
                HttpURLConnection c = (HttpURLConnection)
                        new URL(pc + "/api/interfone/resposta-texto").openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(4000);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(corpo.toString().getBytes("UTF-8"));
                }
                Log.i(TAG, "vigia avisou no interfone: HTTP "
                        + c.getResponseCode());
                c.disconnect();
            } catch (Exception e) {
                Log.w(TAG, "vigia nao conseguiu avisar (PC fora?)", e);
            }
        }).start();
    }
}
