package br.marcio.ultronlauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Item 21: ar-condicionado LG direto da Echo via ThinQ Connect API
 * oficial (nuvem LG, sem PC, sem Home Assistant). Autenticacao por
 * Personal Access Token criado pelo Marcio em connect-pat.lgthinq.com;
 * token mora SO nas prefs desta Echo, nunca em log/chat/repo.
 * Regiao Americas (api-aic), pais BR.
 */
public class ArLg {
    static final String TAG = "UltronArLg";
    static final String URL_TOKEN = "https://connect-pat.lgthinq.com";
    private static final String BASE = "https://api-aic.lgthinq.com";
    // chave publica de cliente publicada pela LG p/ ThinQ Connect (PAT)
    private static final String API_KEY = "v6GFvkweNo7DK7yD3ylIZ9w52aKBU0eJ7wLXkSR3";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ultron", Context.MODE_PRIVATE);
    }

    static boolean temToken(Context c) {
        return !prefs(c).getString("lg_token", "").isEmpty();
    }

    static String aparelhoNome(Context c) {
        return prefs(c).getString("lg_aparelho_nome", "");
    }

    private static String clientId(Context c) {
        String id = prefs(c).getString("lg_client_id", "");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString();
            prefs(c).edit().putString("lg_client_id", id).apply();
        }
        return id;
    }

    private static String messageId() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return Base64.encodeToString(b,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    /** Chamada HTTPS; devolve JSONObject da resposta ou lanca com msg curta. */
    private static JSONObject chamar(Context c, String metodo, String caminho,
                                     JSONObject corpo) throws Exception {
        String token = prefs(c).getString("lg_token", "");
        if (token.isEmpty()) throw new Exception("sem token LG ainda");
        HttpURLConnection con = (HttpURLConnection)
                new URL(BASE + caminho).openConnection();
        con.setRequestMethod(metodo);
        con.setConnectTimeout(15000);
        con.setReadTimeout(20000);
        con.setRequestProperty("Authorization", "Bearer " + token);
        con.setRequestProperty("x-api-key", API_KEY);
        con.setRequestProperty("x-country", "BR");
        con.setRequestProperty("x-client-id", clientId(c));
        con.setRequestProperty("x-message-id", messageId());
        con.setRequestProperty("x-service-phase", "OP");
        if (corpo != null) {
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("x-conditional-control", "true");
            try (OutputStream os = con.getOutputStream()) {
                os.write(corpo.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        int codigo = con.getResponseCode();
        InputStream in = codigo < 400 ? con.getInputStream()
                : con.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String linha;
                while ((linha = r.readLine()) != null) sb.append(linha);
            }
        }
        JSONObject json = sb.length() == 0 ? new JSONObject()
                : new JSONObject(sb.toString());
        if (codigo >= 400) {
            String msg = json.optJSONObject("error") != null
                    ? json.optJSONObject("error").optString("message", "")
                    : "";
            Log.i(TAG, metodo + " " + caminho + " -> HTTP " + codigo);
            throw new Exception("LG respondeu HTTP " + codigo
                    + (msg.isEmpty() ? "" : ": " + msg)
                    + (codigo == 401 || codigo == 403
                       ? " (token invalido ou sem escopo?)" : ""));
        }
        Log.i(TAG, metodo + " " + caminho + " -> HTTP " + codigo);
        return json;
    }

    /** Lista aparelhos, escolhe o ar, salva id+nome. Texto p/ tela. */
    static String testarEListar(Context c) {
        try {
            JSONObject r = chamar(c, "GET", "/devices", null);
            JSONArray lista = r.optJSONArray("response");
            if (lista == null || lista.length() == 0)
                return "Token aceito, mas nenhum aparelho na conta. "
                        + "O ar esta no app LG ThinQ desta conta? Token "
                        + "criado antes de adicionar o ar nao enxerga ele.";
            StringBuilder sb = new StringBuilder("Aparelhos na conta LG:\n");
            String arId = "", arNome = "";
            for (int i = 0; i < lista.length(); i++) {
                JSONObject d = lista.getJSONObject(i);
                JSONObject info = d.optJSONObject("deviceInfo");
                String tipo = info != null ? info.optString("deviceType", "") : "";
                String nome = info != null ? info.optString("alias", "") : "";
                sb.append("• ").append(nome.isEmpty() ? "(sem nome)" : nome)
                        .append(" — ").append(tipo).append("\n");
                if (tipo.toUpperCase().contains("AIR_CONDITIONER")
                        && arId.isEmpty()) {
                    arId = d.optString("deviceId", "");
                    arNome = nome;
                }
            }
            if (!arId.isEmpty()) {
                prefs(c).edit().putString("lg_device_id", arId)
                        .putString("lg_aparelho_nome", arNome).apply();
                sb.append("Ar selecionado: ").append(arNome)
                        .append(". Controles liberados.");
            } else {
                sb.append("Nenhum ar-condicionado na lista.");
            }
            return sb.toString();
        } catch (Exception e) {
            return "Falhou: " + e.getMessage();
        }
    }

    private static String deviceId(Context c) throws Exception {
        String id = prefs(c).getString("lg_device_id", "");
        if (id.isEmpty()) {
            testarEListar(c);
            id = prefs(c).getString("lg_device_id", "");
        }
        if (id.isEmpty()) throw new Exception(
                "ar nao encontrado; toque TESTAR CONEXAO na tela CASA");
        return id;
    }

    /** Estado legivel do ar (ligado/modo/temperaturas). */
    static String estado(Context c) {
        try {
            JSONObject r = chamar(c, "GET",
                    "/devices/" + deviceId(c) + "/state", null);
            JSONObject s = r.optJSONObject("response");
            if (s == null) return "LG nao devolveu estado.";
            String op = s.optJSONObject("operation") != null
                    ? s.optJSONObject("operation")
                            .optString("airConOperationMode", "") : "";
            String modo = s.optJSONObject("airConJobMode") != null
                    ? s.optJSONObject("airConJobMode")
                            .optString("currentJobMode", "") : "";
            JSONObject t = s.optJSONObject("temperature");
            String atual = t != null && t.has("currentTemperature")
                    ? t.optString("currentTemperature") : "?";
            String alvo = t != null && t.has("targetTemperature")
                    ? t.optString("targetTemperature") : "?";
            boolean ligado = "POWER_ON".equals(op);
            return (aparelhoNome(c).isEmpty() ? "Ar" : aparelhoNome(c))
                    + ": " + (ligado ? "LIGADO" : "desligado")
                    + (modo.isEmpty() ? "" : ", modo " + modoPt(modo))
                    + ", alvo " + alvo + "°C, ambiente " + atual + "°C";
        } catch (Exception e) {
            return "Estado indisponivel: " + e.getMessage();
        }
    }

    private static String controlar(Context c, JSONObject corpo, String ok) {
        try {
            chamar(c, "POST", "/devices/" + deviceId(c) + "/control", corpo);
            return ok;
        } catch (Exception e) {
            return "Nao deu: " + e.getMessage();
        }
    }

    static String ligar(Context c) {
        try {
            return controlar(c, new JSONObject().put("operation",
                    new JSONObject().put("airConOperationMode", "POWER_ON")),
                    "Ar ligado.");
        } catch (Exception e) { return "Nao deu: " + e.getMessage(); }
    }

    static String desligar(Context c) {
        try {
            return controlar(c, new JSONObject().put("operation",
                    new JSONObject().put("airConOperationMode", "POWER_OFF")),
                    "Ar desligado.");
        } catch (Exception e) { return "Nao deu: " + e.getMessage(); }
    }

    static String temperatura(Context c, int graus) {
        int g = Math.max(16, Math.min(30, graus));
        try {
            JSONObject corpo = new JSONObject().put("temperature",
                    new JSONObject().put("targetTemperature", g));
            String r = controlar(c, corpo, "Ar em " + g + " graus.");
            return r;
        } catch (Exception e) { return "Nao deu: " + e.getMessage(); }
    }

    static String modo(Context c, String modoLg) {
        try {
            JSONObject corpo = new JSONObject().put("airConJobMode",
                    new JSONObject().put("currentJobMode", modoLg));
            return controlar(c, corpo, "Modo " + modoPt(modoLg) + ".");
        } catch (Exception e) { return "Nao deu: " + e.getMessage(); }
    }

    static String modoPt(String m) {
        switch (m) {
            case "COOL": return "frio";
            case "HEAT": return "quente";
            case "AIR_DRY": return "seco/desumidificar";
            case "FAN": return "ventilador";
            case "AUTO": return "automatico";
            case "ENERGY_SAVING": return "economia";
            default: return m.toLowerCase();
        }
    }


    /** Detalhe estruturado p/ painel contextual (segurar o Ar). */
    static class Detalhe {
        boolean conhecido=false, ligado=false;
        String alvo="?", ambiente="?", modo="", ventilador="";
        Boolean oscilaCimaBaixo=null, oscilaEsqDir=null;
        String texto="";
    }
    static Detalhe detalhe(Context c) {
        Detalhe d=new Detalhe();
        try {
            JSONObject r=chamar(c,"GET","/devices/"+deviceId(c)+"/state",null);
            JSONObject s=r.optJSONObject("response");
            if(s==null){d.texto="LG nao devolveu estado.";return d;}
            JSONObject op=s.optJSONObject("operation");
            d.ligado=op!=null&&"POWER_ON".equals(op.optString("airConOperationMode",""));
            JSONObject jm=s.optJSONObject("airConJobMode");
            d.modo=jm!=null?jm.optString("currentJobMode",""):"";
            JSONObject t=s.optJSONObject("temperature");
            if(t!=null){d.alvo=t.optString("targetTemperature","?");d.ambiente=t.optString("currentTemperature","?");}
            JSONObject af=s.optJSONObject("airFlow");
            if(af!=null)d.ventilador=af.optString("windStrength","");
            JSONObject wd=s.optJSONObject("windDirection");
            if(wd!=null){
                d.oscilaCimaBaixo=boolFlex(wd,"windRotateUpDown","rotateUpDown");
                d.oscilaEsqDir=boolFlex(wd,"windRotateLeftRight","rotateLeftRight");
            }
            d.conhecido=true; d.texto=estado(c);
        } catch(Exception e){ d.texto="Estado indisponivel: "+e.getMessage(); }
        return d;
    }
    private static Boolean boolFlex(JSONObject o,String a,String b){
        for(String k:new String[]{a,b}) if(o.has(k)){
            Object v=o.opt(k);
            if(v instanceof Boolean)return (Boolean)v;
            String x=String.valueOf(v).toUpperCase();
            if(x.contains("ON")||x.equals("TRUE")||x.equals("1"))return true;
            if(x.contains("OFF")||x.equals("FALSE")||x.equals("0"))return false;
        }
        return null;
    }
    static String ventilador(Context c,String forca){
        try{ return controlar(c,new JSONObject().put("airFlow",
            new JSONObject().put("windStrength",forca)),
            "Ventilador "+forca.toLowerCase()+"."); }
        catch(Exception e){return "Nao deu: "+e.getMessage();}
    }
    /** Oscilacao palheta; ThinQ Connect so expoe swing on/off (sem angulo fixo). */
    static String oscilacao(Context c,boolean cimaBaixo,boolean liga){
        String[] chaves=cimaBaixo?new String[]{"windRotateUpDown","rotateUpDown"}
                                 :new String[]{"windRotateLeftRight","rotateLeftRight"};
        String ultimo="";
        for(String k:chaves){
            try{ String r=controlar(c,new JSONObject().put("windDirection",
                new JSONObject().put(k,liga)),
                (cimaBaixo?"Palheta cima/baixo ":"Palheta esquerda/direita ")
                +(liga?"oscilando.":"parada."));
                if(!r.startsWith("Nao deu"))return r; ultimo=r;
            }catch(Exception e){ultimo="Nao deu: "+e.getMessage();}
        }
        return ultimo+" (modelo pode nao suportar pela API)";
    }

    private static String normalizar(String s) {
        String n = Normalizer.normalize(s.toLowerCase(),
                Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^a-z0-9 ]", " ").replaceAll(" +", " ").trim();
    }

    /**
     * Comando local de voz do ar; null = nao e comando de ar (cai no
     * cerebro). Sem token, responde honesto apontando a tela CASA.
     */
    static String comandoVoz(Context c, String msg) {
        if (msg == null) return null;
        String m = " " + normalizar(msg) + " ";
        boolean falaAr = m.contains(" ar ") || m.contains("ar condicionado")
                || m.contains("clima");
        if (!falaAr) return null;
        Matcher temp = Pattern.compile(
                "(?:ar|clima)(?: condicionado)? (?:em|para|a) (\\d{2})")
                .matcher(m);
        boolean liga = m.contains("liga") || m.contains("ligar")
                || m.contains("acende");
        boolean desliga = m.contains("desliga") || m.contains("desligar")
                || m.contains("apaga");
        String modoLg = null;
        if (m.contains("frio") || m.contains("gelado")) modoLg = "COOL";
        else if (m.contains("quente") || m.contains("aquecer")) modoLg = "HEAT";
        else if (m.contains("seco") || m.contains("desumid")) modoLg = "AIR_DRY";
        else if (m.contains("ventilador")) modoLg = "FAN";
        else if (m.contains("automatico")) modoLg = "AUTO";
        if (!temp.find() && !liga && !desliga && modoLg == null
                && !m.contains("temperatura") && !m.contains("como esta"))
            return null;
        if (!temToken(c))
            return "O ar LG ainda nao esta conectado. Abre a tela CASA, "
                    + "escaneia o QR, cria o token da LG e cola la uma vez.";
        temp.reset();
        if (desliga) return desligar(c);
        StringBuilder sb = new StringBuilder();
        if (liga) sb.append(ligar(c)).append(" ");
        if (modoLg != null) sb.append(modo(c, modoLg)).append(" ");
        if (temp.find())
            sb.append(temperatura(c, Integer.parseInt(temp.group(1))));
        if (sb.length() == 0) return estado(c);
        return sb.toString().trim();
    }
}
