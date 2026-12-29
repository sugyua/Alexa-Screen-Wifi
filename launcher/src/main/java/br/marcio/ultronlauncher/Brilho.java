package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.provider.Settings;
import android.util.Log;
import android.view.WindowManager;

/**
 * Brilho pela LUZ DO QUARTO (sensor ALS tcs3400 da Echo), nao pelo relogio.
 * Luz acesa = brilho alto; escuro = baixo. Media movel + histerese p/ nao
 * piscar. Vale p/ tela inteira (janela + sistema quando permitido):
 * capa do album e resto sempre no mesmo brilho, sem overlay parcial.
 */
class Brilho implements SensorEventListener {
    static final String TAG = "UltronBrilho";
    static volatile float luxAtual = -1f;
    static volatile float nivelAtual = 0.8f; // 0..1
    /** Presenca: 1 = normal (ALS); 0.2 = sem ninguem, escurece forte. */
    static volatile float fatorPresenca = 1f;
    /**
     * REGRA do Marcio: spacedesk Viewer em primeiro plano (4a tela do
     * Windows) = brilho 100% sempre, sem excecao. Quem liga/desliga e
     * o QuartaTelaBrilho; sensor e presenca nao escurecem nesse modo.
     */
    static volatile boolean quartaTelaAtiva = false;
    /** Modo noturno: tela apagada (preto + brilho 0). 4a tela vence. */
    static volatile boolean noturnoAtivo = false;

    /** Sensor raw RGBW do tcs3400 (amazon.sensor.rgbw) — item 16. */
    static final int TIPO_RGBW = 65606;
    static volatile float[] rgbwAtual = null;

    private final Context contexto;
    private SensorManager sensores;
    private float luxSuave = -1f;
    private long ultimoLog = 0;
    private long ultimoLogRgbw = 0;

    Brilho(Context c) { contexto = c.getApplicationContext(); }

    void comecar() {
        sensores = (SensorManager) contexto.getSystemService(Context.SENSOR_SERVICE);
        if (sensores == null) return;
        Sensor luz = sensores.getDefaultSensor(Sensor.TYPE_LIGHT);
        if (luz == null) {
            Log.w(TAG, "sem sensor de luz TYPE_LIGHT neste aparelho");
            return;
        }
        sensores.registerListener(this, luz, SensorManager.SENSOR_DELAY_NORMAL);
        Log.i(TAG, "ouvindo sensor de luz: " + luz.getName());
        // Raw RGBW (tcs3400): so log/comparacao por enquanto; o brilho
        // segue no lux virtual calibrado ate o raw provar ser melhor.
        try {
            Sensor rgbw = sensores.getDefaultSensor(TIPO_RGBW);
            if (rgbw != null) {
                sensores.registerListener(this, rgbw,
                        SensorManager.SENSOR_DELAY_NORMAL);
                Log.i(TAG, "ouvindo rgbw raw: " + rgbw.getName()
                        + " vendor=" + rgbw.getVendor());
            } else {
                Log.w(TAG, "sem sensor rgbw raw (tipo " + TIPO_RGBW + ")");
            }
        } catch (Exception e) {
            Log.w(TAG, "rgbw raw nao registrou", e);
        }
    }

    void parar() {
        if (sensores != null) sensores.unregisterListener(this);
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == TIPO_RGBW) {
            rgbwAtual = e.values.clone();
            long agora = System.currentTimeMillis();
            if (agora - ultimoLogRgbw > 30000) {
                ultimoLogRgbw = agora;
                StringBuilder sb = new StringBuilder("rgbw raw:");
                for (float v : e.values) sb.append(' ').append(v);
                sb.append(" | lux virtual=").append(luxAtual);
                Log.i(TAG, sb.toString());
            }
            return;
        }
        float lux = Math.max(0f, e.values[0]);
        luxAtual = lux;
        // media movel: transicao suave, sem piscar com sombra passageira
        luxSuave = luxSuave < 0 ? lux : luxSuave * 0.75f + lux * 0.25f;
        float alvo = nivelParaLux(luxSuave);
        if (Math.abs(alvo - nivelAtual) >= 0.03f) { // histerese
            nivelAtual = nivelAtual + (alvo - nivelAtual) * 0.5f;
            aplicarSistema(contexto, nivelAtual * fatorPresenca);
        }
        long agora = System.currentTimeMillis();
        if (agora - ultimoLog > 30000) {
            ultimoLog = agora;
            Log.i(TAG, "luz do quarto lux=" + lux
                    + " suave=" + luxSuave
                    + " brilho=" + Math.round(nivelAtual * 100) + "%");
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int precisao) {}

    /**
     * Curva calibrada no sensor dela (29/12): escuro ~1 lux, luz do quarto
     * acesa ~16 lux (188 com luz direta). 16 lux ja e brilho alto.
     * 1 lux=10%, 2=29%, 5=55%, 16=86%, 25+=100%.
     */
    static float nivelParaLux(float lux) {
        if (lux <= 1f) return 0.10f;
        double t = Math.log10(lux) / Math.log10(25.0);
        return 0.10f + 0.90f * (float) Math.max(0, Math.min(1, t));
    }

    /** Brilho do sistema inteiro (Spotify incluso), se tiver permissao. */
    static void aplicarSistema(Context c, float nivel) {
        if (quartaTelaAtiva) nivel = 1f; // 4a tela: 100% sem excecao
        else if (noturnoAtivo) nivel = 0f; // noturno: apagada
        try {
            if (Settings.System.canWrite(c)) {
                Settings.System.putInt(c.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Settings.System.putInt(c.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS,
                        noturnoAtivo && !quartaTelaAtiva ? 0
                                : Math.max(10, Math.round(nivel * 255)));
            }
        } catch (Exception e) {
            Log.w(TAG, "brilho do sistema nao aplicado", e);
        }
    }

    /** Brilho da janela desta tela (capa e resto juntos, sem alpha). */
    static void aplicarJanela(Activity a) {
        WindowManager.LayoutParams lp = a.getWindow().getAttributes();
        lp.screenBrightness = quartaTelaAtiva ? 1f
                : noturnoAtivo ? 0f
                : Math.max(0.05f, nivelAtual * fatorPresenca);
        a.getWindow().setAttributes(lp);
    }
}
