package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Cerebro Gemini direto da Echo (item 14). A chave e digitada UMA vez pelo
 * Marcio na tela de configuracao e fica so nas prefs dela ("gemini_chave").
 * Nunca vai p/ log, nunca sai da Echo alem do header HTTPS p/ o Google.
 * Funciona sem PC. Sem chave ou sem internet: devolve null e quem chama
 * cai p/ o cerebro local do PC (KoboldCpp via servidor 8790).
 *
 * Modelo provado em 29/12/2026 com a chave dele (via cofre do Muse):
 * gemini-3.5-flash-lite respondeu 200 em PT-BR. gemini-flash-latest deu
 * 503 (demanda alta) e gemini-2.5-flash deu 404 p/ usuario novo, por isso
 * o padrao e o 3.5-flash-lite, com reserva no flash-latest.
 */
public final class CerebroGemini {
    private static final String TAG = "UltronGemini";
    private static final String BASE =
            "https://generativelanguage.googleapis.com/v1beta/models/";
    public static final String MODELO_PADRAO = "gemini-3.5-flash-lite";
    public static final String MODELO_RESERVA = "gemini-flash-latest";
    private static final String SISTEMA =
            "Voce e Ultron, assistente da Echo do Marcio. Responda em portugues "
            + "brasileiro, curto e direto (1 a 3 frases, vai ser falado em voz alta), "
            + "tom grave e confiante, sem emoji e sem markdown.";

    /** Historico curto em memoria: pares [pergunta, resposta], max 6 trocas. */
    private static final Deque<String[]> historico = new ArrayDeque<>();

    private CerebroGemini() {}

    public static boolean temChave(Context ctx) {
        return !chave(ctx).isEmpty();
    }

    private static String chave(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("ultron", Context.MODE_PRIVATE);
        return p.getString("gemini_chave", "").trim();
    }

    /** Chamada bloqueante: rodar fora da thread principal. Null = usar reserva. */
    public static String perguntar(Context ctx, String pergunta) {
        String chave = chave(ctx);
        if (chave.isEmpty() || pergunta == null || pergunta.trim().isEmpty()) return null;
        String r = chamar(chave, MODELO_PADRAO, pergunta);
        if (r == null) r = chamar(chave, MODELO_RESERVA, pergunta);
        if (r != null) {
            historico.addLast(new String[]{pergunta, r});
            while (historico.size() > 6) historico.removeFirst();
        }
        return r;
    }

    private static String chamar(String chave, String modelo, String pergunta) {
        HttpURLConnection c = null;
        try {
            JSONObject corpo = new JSONObject();
            corpo.put("systemInstruction", new JSONObject().put("parts",
                    new JSONArray().put(new JSONObject().put("text", SISTEMA))));
            JSONArray contents = new JSONArray();
            for (String[] troca : historico) {
                contents.put(turno("user", troca[0]));
                contents.put(turno("model", troca[1]));
            }
            contents.put(turno("user", pergunta));
            corpo.put("contents", contents);
            corpo.put("generationConfig", new JSONObject()
                    .put("maxOutputTokens", 300).put("temperature", 0.7));

            c = (HttpURLConnection) new URL(BASE + modelo + ":generateContent")
                    .openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(30000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("x-goog-api-key", chave);
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
            }
            int codigo = c.getResponseCode();
            if (codigo != 200) {
                Log.w(TAG, modelo + " HTTP " + codigo); // sem corpo: nao vaza nada
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    c.getInputStream(), StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = br.readLine()) != null) sb.append(linha);
            }
            JSONArray parts = new JSONObject(sb.toString())
                    .getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts");
            StringBuilder texto = new StringBuilder();
            for (int i = 0; i < parts.length(); i++)
                texto.append(parts.getJSONObject(i).optString("text", ""));
            String r = texto.toString().trim();
            Log.i(TAG, modelo + " ok, " + r.length() + " chars");
            return r.isEmpty() ? null : r;
        } catch (Exception e) {
            Log.w(TAG, modelo + " falhou: " + e.getClass().getSimpleName());
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static JSONObject turno(String papel, String texto) throws Exception {
        return new JSONObject().put("role", papel).put("parts",
                new JSONArray().put(new JSONObject().put("text", texto)));
    }

    public static final String MODELO_TTS = "gemini-3.1-flash-tts-preview";
    public static final String MODELO_TTS_RESERVA = "gemini-2.5-flash-preview-tts";

    /** Voz de saida sem PC: TTS da API Gemini (PCM 24kHz). Bloqueante.
     *  Provado em 29/12/2026 com a chave dele via cofre: 200 audio/l16
     *  rate=24000 nos dois modelos. False = sem chave/sem rede, usar reserva. */
    public static boolean falar(Context ctx, String texto) {
        String chave = chave(ctx);
        if (chave.isEmpty() || texto == null || texto.trim().isEmpty()) return false;
        return falarModelo(chave, MODELO_TTS, texto)
                || falarModelo(chave, MODELO_TTS_RESERVA, texto);
    }

    private static boolean falarModelo(String chave, String modelo, String texto) {
        HttpURLConnection c = null;
        try {
            JSONObject voz = new JSONObject().put("prebuiltVoiceConfig",
                    new JSONObject().put("voiceName", "Charon"));
            JSONObject corpo = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject()
                            .put("role", "user").put("parts", new JSONArray().put(
                                    new JSONObject().put("text",
                                            "Diga em portugues brasileiro, voz grave "
                                            + "e confiante: " + texto)))))
                    .put("generationConfig", new JSONObject()
                            .put("responseModalities", new JSONArray().put("AUDIO"))
                            .put("speechConfig", new JSONObject()
                                    .put("voiceConfig", voz)));
            c = (HttpURLConnection) new URL(BASE + modelo + ":generateContent")
                    .openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(60000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("x-goog-api-key", chave);
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() != 200) {
                Log.w(TAG, modelo + " TTS HTTP " + c.getResponseCode());
                return false;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    c.getInputStream(), StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = br.readLine()) != null) sb.append(linha);
            }
            JSONObject inline = new JSONObject(sb.toString())
                    .getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                    .getJSONObject(0).getJSONObject("inlineData");
            byte[] pcm = Base64.decode(inline.getString("data"), Base64.DEFAULT);
            int taxa = 24000;
            String mime = inline.optString("mimeType", "");
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("rate=(\\d+)").matcher(mime);
            if (m.find()) taxa = Integer.parseInt(m.group(1));
            AudioTrack trilha = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(taxa)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(pcm.length, 4096))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            trilha.write(pcm, 0, pcm.length);
            trilha.play();
            Thread.sleep(pcm.length * 1000L / (taxa * 2) + 300);
            trilha.release();
            Log.i(TAG, modelo + " TTS ok, " + pcm.length + " bytes PCM");
            return true;
        } catch (Exception e) {
            Log.w(TAG, modelo + " TTS falhou: " + e.getClass().getSimpleName());
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Transcreve WAV 16kHz mono ouvindo o audio (fallback do Vosk pequeno,
     *  que come verbos tipo "desliga a luz"). Bloqueante. Null = falhou. */
    public static String transcreverAudio(Context ctx, byte[] wav) {
        String chave = chave(ctx);
        if (chave.isEmpty() || wav == null || wav.length < 1000) return null;
        String r = transcreverModelo(chave, MODELO_PADRAO, wav);
        if (r == null) r = transcreverModelo(chave, MODELO_RESERVA, wav);
        return r;
    }

    private static String transcreverModelo(String chave, String modelo, byte[] wav) {
        HttpURLConnection c = null;
        try {
            JSONObject corpo = new JSONObject().put("contents", new JSONArray().put(
                    new JSONObject().put("role", "user").put("parts", new JSONArray()
                            .put(new JSONObject().put("text",
                                    "Transcreva exatamente o que a pessoa falou neste "
                                    + "audio em portugues brasileiro. Responda SO com a "
                                    + "transcricao, sem aspas e sem explicacao. Se nao "
                                    + "houver fala, responda: NADA"))
                            .put(new JSONObject().put("inlineData", new JSONObject()
                                    .put("mimeType", "audio/wav")
                                    .put("data", Base64.encodeToString(wav, Base64.NO_WRAP)))))))
                    .put("generationConfig", new JSONObject()
                            .put("maxOutputTokens", 120).put("temperature", 0));
            c = (HttpURLConnection) new URL(BASE + modelo + ":generateContent").openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(5000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("x-goog-api-key", chave);
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (c.getResponseCode() != 200) {
                String erro = "";
                try (BufferedReader br = new BufferedReader(new InputStreamReader(
                        c.getErrorStream(), StandardCharsets.UTF_8))) {
                    String l; while ((l = br.readLine()) != null) erro += l;
                } catch (Exception ignored) {}
                Log.w(TAG, modelo + " transcricao HTTP " + c.getResponseCode()
                        + " " + erro.substring(0, Math.min(300, erro.length())));
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    c.getInputStream(), StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = br.readLine()) != null) sb.append(linha);
            }
            JSONArray parts = new JSONObject(sb.toString())
                    .getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts");
            StringBuilder texto = new StringBuilder();
            for (int i = 0; i < parts.length(); i++)
                texto.append(parts.getJSONObject(i).optString("text", ""));
            String r = texto.toString().trim().replaceAll("^\"|\"$", "");
            Log.i(TAG, modelo + " transcreveu " + r.length() + " chars");
            return (r.isEmpty() || r.equalsIgnoreCase("NADA")) ? null : r;
        } catch (Exception e) {
            Log.w(TAG, modelo + " transcricao falhou: " + e.getClass().getSimpleName());
            return null;
        } finally { if (c != null) c.disconnect(); }
    }
}
