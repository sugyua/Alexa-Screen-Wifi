package br.marcio.ultronlauncher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.ParcelUuid;
import android.util.Log;

import java.util.Arrays;
import java.util.Collections;

/**
 * Item 7 - Sensor BLE Xiaomi LYWSD03MMC passivo (BTHome v2 / MiBeacon).
 *
 * HONESTO: o Marcio ainda NAO tem o sensor. Isto e so o parser + o scan
 * passivo prontos; nada foi testado com hardware real e nada deve ser
 * comprado por causa deste arquivo. Conferir versao HW (B1.5/B1.6) antes
 * de qualquer compra/flash (ver 50-ideias-echo.md).
 *
 * Parser puro (sem Android) em {@link #parseBthome(byte[])} e
 * {@link #parseMiBeacon(byte[])}: testavel a seco com payload de exemplo
 * (testes em echo-android/testes-secos/teste_sensor_ble.py, espelho fiel).
 *
 * Integracao pendente (fora deste lote, nao editar Main/CasaActivity):
 * - permissoes BLUETOOTH/BLUETOOTH_ADMIN (+ ACCESS_FINE_LOCATION no
 *   Android 11 p/ scan BLE) no AndroidManifest;
 * - chamar {@link #iniciarScan} de um servico e exibir a leitura.
 * Payload criptografado (BTHome com chave / MiBeacon cifrado) e recusado:
 * sem chave nao ha leitura, nunca inventar valor.
 */
final class SensorBle {
    private SensorBle() {}

    static final ParcelUuid UUID_BTHOME =
            ParcelUuid.fromString("0000fcd2-0000-1000-8000-00805f9b34fb");
    static final ParcelUuid UUID_MIBEACON =
            ParcelUuid.fromString("0000fe95-0000-1000-8000-00805f9b34fb");

    /** Leitura decodificada; campo ausente = NaN / -1. */
    static final class Leitura {
        double temperaturaC = Double.NaN;
        double umidadePct = Double.NaN;
        double tensaoV = Double.NaN;
        double iluminanciaLux = Double.NaN;
        int bateriaPct = -1;
        int pacoteId = -1;
        String formato = "";
        long quandoMs = 0;

        boolean valida() {
            return !Double.isNaN(temperaturaC) || !Double.isNaN(umidadePct)
                    || bateriaPct >= 0;
        }

        String resumo() {
            StringBuilder s = new StringBuilder();
            if (!Double.isNaN(temperaturaC)) s.append(String.format("%.1f°C", temperaturaC));
            if (!Double.isNaN(umidadePct)) {
                if (s.length() > 0) s.append(" · ");
                s.append(String.format("%.0f%% UR", umidadePct));
            }
            if (bateriaPct >= 0) {
                if (s.length() > 0) s.append(" · ");
                s.append("bat ").append(bateriaPct).append('%');
            }
            return s.length() == 0 ? "sem leitura" : s.toString();
        }
    }

    // ------------------------------------------------------------------
    // BTHome v2 (service data do UUID 0xFCD2, sem o UUID na frente).
    // Byte 0 = device info: bits 5-7 versao (2), bit 0 = criptografado.
    // Depois objetos [id][valor little-endian] em ordem crescente de id.
    // Subconjunto que o LYWSD03MMC com firmware BTHome emite:
    //   0x00 packet id      uint8
    //   0x01 bateria        uint8  %
    //   0x02 temperatura    int16  x0.01 °C
    //   0x03 umidade        uint16 x0.01 %
    //   0x05 iluminancia    uint24 x0.01 lux
    //   0x0C tensao         uint16 x0.001 V
    // Objeto desconhecido: para o parse (tamanhos variam, nao chutar).
    // ------------------------------------------------------------------
    static Leitura parseBthome(byte[] d) {
        if (d == null || d.length < 2) return null;
        int info = d[0] & 0xFF;
        int versao = (info >> 5) & 0x07;
        boolean criptografado = (info & 0x01) != 0;
        if (versao != 2 || criptografado) return null;
        Leitura l = new Leitura();
        l.formato = "BTHome v2";
        int i = 1;
        while (i < d.length) {
            int id = d[i] & 0xFF;
            switch (id) {
                case 0x00:
                    if (i + 1 >= d.length) return fim(l);
                    l.pacoteId = d[i + 1] & 0xFF; i += 2; break;
                case 0x01:
                    if (i + 1 >= d.length) return fim(l);
                    l.bateriaPct = d[i + 1] & 0xFF; i += 2; break;
                case 0x02:
                    if (i + 2 >= d.length) return fim(l);
                    l.temperaturaC = int16le(d, i + 1) * 0.01; i += 3; break;
                case 0x03:
                    if (i + 2 >= d.length) return fim(l);
                    l.umidadePct = uint16le(d, i + 1) * 0.01; i += 3; break;
                case 0x05:
                    if (i + 3 >= d.length) return fim(l);
                    l.iluminanciaLux = uint24le(d, i + 1) * 0.01; i += 4; break;
                case 0x0C:
                    if (i + 2 >= d.length) return fim(l);
                    l.tensaoV = uint16le(d, i + 1) * 0.001; i += 3; break;
                default:
                    return fim(l); // desconhecido: nao adivinhar tamanho
            }
        }
        return fim(l);
    }

    // ------------------------------------------------------------------
    // MiBeacon / Xiaomi (service data do UUID 0xFE95), sem criptografia.
    // [frame control uint16 LE][product id uint16 LE][counter uint8]
    // [MAC 6 bytes LE, se frame control bit 4][objetos...]
    // Objeto: [tipo uint16 LE][len uint8][valor]
    //   0x1004 temp+umidade: int16 x0.1 °C, uint16 x0.1 %
    //   0x1006 umidade:      uint16 x0.1 %
    //   0x100A bateria:      uint8 %
    //   0x100D temp+umidade: int16 x0.1 °C, uint16 x0.1 % (variante)
    // Frame control bit 3 = criptografado -> recusa (precisa bindkey).
    // ------------------------------------------------------------------
    static Leitura parseMiBeacon(byte[] d) {
        if (d == null || d.length < 5) return null;
        int fc = uint16le(d, 0);
        boolean criptografado = (fc & 0x0008) != 0;
        boolean temMac = (fc & 0x0010) != 0;
        boolean temObjeto = (fc & 0x0040) != 0;
        if (criptografado || !temObjeto) return null;
        int i = 5; // fc(2) + product(2) + counter(1)
        if (temMac) i += 6;
        if (i >= d.length) return null;
        Leitura l = new Leitura();
        l.formato = "MiBeacon";
        while (i + 3 <= d.length) {
            int tipo = uint16le(d, i);
            int len = d[i + 2] & 0xFF;
            int v = i + 3;
            if (v + len > d.length) break;
            switch (tipo) {
                case 0x1004:
                case 0x100D:
                    if (len >= 4) {
                        l.temperaturaC = int16le(d, v) * 0.1;
                        l.umidadePct = uint16le(d, v + 2) * 0.1;
                    }
                    break;
                case 0x1006:
                    if (len >= 2) l.umidadePct = uint16le(d, v) * 0.1;
                    break;
                case 0x100A:
                    if (len >= 1) l.bateriaPct = d[v] & 0xFF;
                    break;
                default:
                    break; // objeto conhecido o tamanho: so pular
            }
            i = v + len;
        }
        return fim(l);
    }

    private static Leitura fim(Leitura l) {
        l.quandoMs = System.currentTimeMillis();
        return l.valida() ? l : null;
    }

    private static int uint16le(byte[] d, int i) {
        return (d[i] & 0xFF) | ((d[i + 1] & 0xFF) << 8);
    }

    private static int int16le(byte[] d, int i) {
        return (short) uint16le(d, i);
    }

    private static int uint24le(byte[] d, int i) {
        return (d[i] & 0xFF) | ((d[i + 1] & 0xFF) << 8) | ((d[i + 2] & 0xFF) << 16);
    }

    static byte[] deHex(String hex) {
        String h = hex.replaceAll("[^0-9a-fA-F]", "");
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Scan passivo (nao chamado ainda: falta permissao no manifest e um
    // servico dono). Filtra pelos dois UUIDs; MAC opcional nas prefs
    // "sensor_ble_mac" (vazio = qualquer sensor compativel).
    // ------------------------------------------------------------------
    interface Ouvinte { void leitura(Leitura l, String mac, int rssi); }

    private static ScanCallback callback;

    static synchronized boolean iniciarScan(Context ctx, Ouvinte ouvinte) {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) return false;
            BluetoothLeScanner sc = ad.getBluetoothLeScanner();
            if (sc == null) return false;
            String macAlvo = ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE)
                    .getString("sensor_ble_mac", "");
            callback = new ScanCallback() {
                @Override public void onScanResult(int tipo, ScanResult r) {
                    try {
                        if (r.getScanRecord() == null) return;
                        String mac = r.getDevice().getAddress();
                        if (!macAlvo.isEmpty() && !macAlvo.equalsIgnoreCase(mac)) return;
                        byte[] bth = r.getScanRecord().getServiceData(UUID_BTHOME);
                        Leitura l = bth != null ? parseBthome(bth) : null;
                        if (l == null) {
                            byte[] mi = r.getScanRecord().getServiceData(UUID_MIBEACON);
                            if (mi != null) l = parseMiBeacon(mi);
                        }
                        if (l != null && ouvinte != null) {
                            ouvinte.leitura(l, mac, r.getRssi());
                        }
                    } catch (Exception e) {
                        Log.w("SensorBle", "scan: " + e.getMessage());
                    }
                }
            };
            ScanSettings cfg = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
                    .setReportDelay(0)
                    .build();
            sc.startScan(Arrays.asList(
                    new ScanFilter.Builder().setServiceUuid(UUID_BTHOME).build(),
                    new ScanFilter.Builder().setServiceUuid(UUID_MIBEACON).build()),
                    cfg, callback);
            return true;
        } catch (SecurityException e) {
            // Sem permissao BLUETOOTH/localizacao no manifest (pendente).
            Log.w("SensorBle", "sem permissao de scan: " + e.getMessage());
            return false;
        } catch (Exception e) {
            Log.w("SensorBle", "iniciarScan: " + e.getMessage());
            return false;
        }
    }

    static synchronized void pararScan() {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad != null && callback != null && ad.getBluetoothLeScanner() != null) {
                ad.getBluetoothLeScanner().stopScan(callback);
            }
        } catch (Exception ignored) {
        }
        callback = null;
    }

    // Referencia p/ nao gerar warning de import nao usado em builds antigos.
    static final java.util.List<String> FORMATOS =
            Collections.unmodifiableList(Arrays.asList("BTHome v2", "MiBeacon"));
}
