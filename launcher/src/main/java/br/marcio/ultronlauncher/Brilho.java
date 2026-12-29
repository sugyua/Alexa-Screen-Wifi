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

    private final Context contexto;
    private SensorManager sensores;
    private float luxSuave = -1f;
    private long ultimoLog = 0;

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
    }

    void parar() {
        if (sensores != null) sensores.unregisterListener(this);
    }

    @Override public void onSensorChanged(SensorEvent e) {
        float lux = Math.max(0f, e.values[0]);
        luxAtual = lux;
        // media movel: transicao suave, sem piscar com sombra passageira
        luxSuave = luxSuave < 0 ? lux : luxSuave * 0.75f + lux * 0.25f;
        float alvo = nivelParaLux(luxSuave);
        if (Math.abs(alvo - nivelAtual) >= 0.03f) { // histerese
            nivelAtual = nivelAtual + (alvo - nivelAtual) * 0.5f;
            aplicarSistema(contexto, nivelAtual);
        }
        long agora = System.currentTimeMillis();
        if (agora - ultimoLog > 30000) {
            ultimoLog = agora;
            Log.i(TAG, "luz do quarto lux=" + Math.round(lux)
                    + " suave=" + Math.round(luxSuave)
                    + " brilho=" + Math.round(nivelAtual * 100) + "%");
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int precisao) {}

    /** Curva log: quarto escuro ~0-5 lux, luz acesa ~100-500 lux. */
    static float nivelParaLux(float lux) {
        if (lux <= 1f) return 0.08f;
        double t = Math.log10(lux) / Math.log10(500.0); // 1 lux=0, 500 lux=1
        float nivel = 0.08f + 0.92f * (float) Math.max(0, Math.min(1, t));
        return nivel;
    }

    /** Brilho do sistema inteiro (Spotify incluso), se tiver permissao. */
    static void aplicarSistema(Context c, float nivel) {
        try {
            if (Settings.System.canWrite(c)) {
                Settings.System.putInt(c.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Settings.System.putInt(c.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS,
                        Math.max(10, Math.round(nivel * 255)));
            }
        } catch (Exception e) {
            Log.w(TAG, "brilho do sistema nao aplicado", e);
        }
    }

    /** Brilho da janela desta tela (capa e resto juntos, sem alpha). */
    static void aplicarJanela(Activity a) {
        WindowManager.LayoutParams lp = a.getWindow().getAttributes();
        lp.screenBrightness = nivelAtual;
        a.getWindow().setAttributes(lp);
    }
}
