package br.marcio.ultronlauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Interfone interno (ideia 6): busca mensagens do celular/PC no servidor
 * da casa a cada 3s e abre a tela do interfone tocando alto.
 * Sem PC configurado/ligado, fica quieto (Echo autonoma).
 */
public class InterfoneService extends Service {
    static final String TAG = "UltronInterfone";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean rodando = false;
    private long ultimoIdTratado = -1;

    static void iniciar(Context c) {
        Intent i = new Intent(c, InterfoneService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(8, notificacao());
        if (!rodando) {
            rodando = true;
            handler.post(this::ciclo);
            Log.i(TAG, "servico do interfone ligado (busca a cada 3s)");
        }
        return START_STICKY;
    }

    private Notification notificacao() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    "interfone", "Interfone interno", NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, InterfoneActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "interfone")
                : new Notification.Builder(this);
        return b.setContentTitle("Interfone interno")
                .setContentText("Ouvindo mensagens do celular/PC na rede de casa.")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void ciclo() {
        // regra: spacedesk na frente = brilho 100% sem excecao
        QuartaTelaBrilho.verificar(this);
        new Thread(this::buscar, "interfone-busca").start();
        handler.postDelayed(this::ciclo, 3000);
    }

    private void buscar() {
        String pc = WakeService.prefs(this).getString("pc_url", "");
        if (pc.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(MainActivity.baixar(pc + "/api/interfone/pendentes"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.getJSONObject(i);
                long id = m.optLong("id", -1);
                if (id <= ultimoIdTratado) continue;
                tratar(pc, m);
                ultimoIdTratado = id;
            }
        } catch (Exception e) {
            // PC desligado ou servidor antigo sem a rota: silencioso
        }
    }

    private void tratar(String pc, JSONObject m) throws Exception {
        long id = m.getLong("id");
        String tipo = m.optString("tipo", "texto");
        String arquivo = "";
        if ("audio".equals(tipo) || "video".equals(tipo)) {
            String mime = m.optString("mime", "audio/mp4");
            String ext = "video".equals(tipo)
                    ? (mime.contains("webm") ? "webm" : "mp4")
                    : mime.contains("wav") ? "wav"
                    : mime.contains("webm") ? "webm"
                    : mime.contains("mpeg") ? "mp3" : "m4a";
            File destino = new File(getCacheDir(), "interfone-" + id + "." + ext);
            baixarArquivo(pc + "/api/interfone/audio/" + id, destino);
            arquivo = destino.getAbsolutePath();
            Log.i(TAG, "midia baixada id=" + id + " bytes=" + destino.length());
        }
        confirmar(pc, id);
        Intent i = new Intent(this, InterfoneActivity.class);
        i.putExtra("de", m.optString("de", "Celular"));
        i.putExtra("quando", m.optString("quando", ""));
        i.putExtra("tipo", tipo);
        i.putExtra("texto", m.optString("texto", ""));
        i.putExtra("arquivo", arquivo);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        Log.i(TAG, "abrindo interfone: tipo=" + tipo + " de=" + m.optString("de"));
        startActivity(i);
    }

    private void baixarArquivo(String url, File destino) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        try (InputStream in = c.getInputStream();
             FileOutputStream out = new FileOutputStream(destino)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private void confirmar(String pc, long id) {
        try {
            HttpURLConnection c = (HttpURLConnection)
                    new URL(pc + "/api/interfone/confirmar").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            c.getOutputStream().write(("{\"id\":" + id + "}").getBytes("UTF-8"));
            c.getResponseCode();
            c.disconnect();
        } catch (Exception ignored) {}
    }

    @Override public void onDestroy() {
        rodando = false;
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
