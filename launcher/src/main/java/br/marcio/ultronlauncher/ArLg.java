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
 *
 * Item 1 (LG confiavel): toda chamada de controle leva
 * x-conditional-control:true (sem ele a LG responde HTTP 200 e o ar
 * IGNORA o comando — comportamento documentado pela comunidade a
 * partir do SDK oficial thinqconnect, que sempre manda o header) e
 * leva UMA propriedade por chamada (payload com 2 propriedades:
 * so uma aplica). controlar() impoe isso: payload multi-propriedade
 * e dividido em chamadas sequenciais de 1 propriedade. Alem disso
 * ligar/desligar/temperatura/modo/ventilador/oscilacao CONFIRMAM
 * lendo o estado de volta (item 39) — "ligado" so e dito se leu.
 * MQTT tempo real: ver prepararMqtt()/iniciarMqtt() no fim do
 * arquivo (preparado, DESLIGADO por padrao, aguardando teste ao vivo).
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
        return chamar(c, metodo, caminho, corpo,
                caminho.endsWith("/control"));
    }

    private static JSONObject chamar(Context c, String metodo, String caminho,
                                     JSONObject corpo, boolean condicional)
            throws Exception {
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
        // Item 1: sem este header no controle, HTTP 200 nao significa
        // aplicado (o ar ignora). Com ele, aplica ou devolve erro real.
        if (condicional) con.setRequestProperty("x-conditional-control", "true");
        if (corpo != null) {
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "application/json");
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

    /**
     * Item 1: impoe 1 propriedade por chamada. Payload com varios
     * grupos/propriedades e dividido em chamadas sequenciais (a LG
     * aplica so uma propriedade por POST /control; o resto some com
     * HTTP 200). Lanca na primeira falha; as anteriores ja aplicaram.
     */
    static void controlar(Context c, JSONObject corpo) throws Exception {
        java.util.Iterator<String> grupos = corpo.keys();
        while (grupos.hasNext()) {
            String grupo = grupos.next();
            JSONObject props = corpo.optJSONObject(grupo);
            if (props == null) {
                chamar(c, "POST", "/devices/" + deviceId(c) + "/control",
                        new JSONObject().put(grupo, corpo.opt(grupo)));
                continue;
            }
            java.util.Iterator<String> chaves = props.keys();
            while (chaves.hasNext()) {
                String prop = chaves.next();
                controlarUmaPropriedade(c, grupo, prop, props.opt(prop));
            }
        }
        invalidarCache();
    }

    /**
     * Uma propriedade, uma chamada, com x-conditional-control, via
     * FilaCasa (item 40: serializa com as luzes, retry com backoff —
     * set de propriedade e idempotente, repetir e seguro).
     */
    static void controlarUmaPropriedade(Context c, String grupo, String prop,
                                        Object valor) throws Exception {
        String chave = "targetTemperature".equals(prop)
                || "heatTargetTemperature".equals(prop)
                ? "lg-temperatura" : null;
        FilaCasa.unica().executarEAguardar("ar " + grupo + "." + prop,
                true, chave, () -> {
                    JSONObject corpo = new JSONObject().put(grupo,
                            new JSONObject().put(prop, valor));
                    Log.i(TAG, "control " + grupo + "." + prop);
                    try {
                        chamar(c, "POST",
                                "/devices/" + deviceId(c) + "/control", corpo);
                    } catch (Exception e) {
                        String m = String.valueOf(e.getMessage());
                        if (m.contains("HTTP 401") || m.contains("HTTP 403")
                                || m.contains("sem token"))
                            throw new FilaCasa.NaoRepetir(m);
                        throw e;
                    }
                    invalidarCache();
                    return "ok";
                });
    }

    private static String controlar(Context c, JSONObject corpo, String ok) {
        try {
            controlar(c, corpo);
            return ok;
        } catch (Exception e) {
            return "Nao deu: " + e.getMessage();
        }
    }

    /** Texto honesto a partir da confirmacao (item 39). */
    private static String textoConfirmado(ConfirmacaoEstado.Resultado<?> r,
                                          String ok, String divergente) {
        switch (r.desfecho) {
            case CONFIRMADO: return ok;
            case DIVERGENTE: return divergente;
            case SEM_LEITURA:
                return "Comando enviado, mas nao consegui ler o estado "
                        + "de volta p/ confirmar.";
            default: return "Nao deu: " + r.erro;
        }
    }

    static String ligar(Context c) {
        return textoConfirmado(ConfirmacaoEstado.ar(c, true, null),
                "Ar ligado.",
                "Pedi ligar, mas o ar continua desligado (a LG aceitou "
                        + "e nao aplicou?). Confere no controle/app ThinQ.");
    }

    static String desligar(Context c) {
        return textoConfirmado(ConfirmacaoEstado.ar(c, false, null),
                "Ar desligado.",
                "Pedi desligar, mas o ar continua ligado. "
                        + "Confere no controle/app ThinQ.");
    }

    static String temperatura(Context c, int graus) {
        final int g = Math.max(16, Math.min(30, graus));
        ConfirmacaoEstado.Resultado<Integer> r = ConfirmacaoEstado.executar(g,
                () -> controlarUmaPropriedade(c, "temperature",
                        "targetTemperature", g),
                () -> alvoLido(c),
                ConfirmacaoEstado.ESPERAS_NUVEM, null);
        // Relato de outro modelo (RAC_056905_WW): targetTemperature so
        // aceita 18-30; 16/17 iria em heatTargetTemperature. Nao
        // confirmado no ar do Marcio: so tenta se a leitura divergiu.
        if (r.desfecho == ConfirmacaoEstado.Desfecho.DIVERGENTE && g < 18) {
            r = ConfirmacaoEstado.executar(g,
                    () -> controlarUmaPropriedade(c, "temperature",
                            "heatTargetTemperature", g),
                    () -> alvoLido(c),
                    ConfirmacaoEstado.ESPERAS_NUVEM, null);
        }
        return textoConfirmado(r, "Ar em " + g + " graus.",
                "Pedi " + g + " graus, mas o alvo lido e " + r.real + ".");
    }

    private static Integer alvoLido(Context c) {
        Detalhe d = detalhe(c, true);
        if (!d.conhecido) return null;
        try {
            return Integer.parseInt(d.alvo.replaceAll("[^0-9-]", ""));
        } catch (Exception e) { return null; }
    }

    static String modo(Context c, String modoLg) {
        ConfirmacaoEstado.Resultado<String> r = ConfirmacaoEstado.executar(modoLg,
                () -> controlarUmaPropriedade(c, "airConJobMode",
                        "currentJobMode", modoLg),
                () -> {
                    Detalhe d = detalhe(c, true);
                    return d.conhecido && !d.modo.isEmpty() ? d.modo : null;
                },
                ConfirmacaoEstado.ESPERAS_NUVEM, null);
        return textoConfirmado(r, "Modo " + modoPt(modoLg) + ".",
                "Pedi modo " + modoPt(modoLg) + ", mas o modo lido e "
                        + modoPt(String.valueOf(r.real)) + ".");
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
        String direcao=""; // angulo/posicao exata, se a API um dia expor
        String texto="";
    }
    // Cache curto do estado: a tela pede detalhe+estado juntos e a LG
    // tem cota de chamadas (1314). 4s; controle invalida na hora.
    private static volatile Detalhe cacheDetalhe;
    private static volatile long cacheEmMs;

    static void invalidarCache() {
        cacheDetalhe = null;
        cacheEmMs = 0;
    }

    static Detalhe detalhe(Context c) {
        return detalhe(c, false);
    }

    static Detalhe detalhe(Context c, boolean forcarLeitura) {
        Detalhe emCache = cacheDetalhe;
        if (!forcarLeitura && emCache != null && emCache.conhecido
                && System.currentTimeMillis() - cacheEmMs < 4000) {
            return emCache;
        }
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
                // investigacao palheta: loga so NOMES de chaves (sem
                // segredo) e procura qualquer posicao/angulo exato que
                // o modelo exponha alem do swing on/off oficial.
                StringBuilder chaves=new StringBuilder();
                java.util.Iterator<String> it=wd.keys();
                while(it.hasNext()){
                    String k=it.next(); chaves.append(k).append(' ');
                    String kl=k.toLowerCase();
                    if((kl.contains("angle")||kl.contains("position")
                            ||kl.contains("direction")||kl.contains("vane")
                            ||kl.contains("step"))
                            &&!kl.contains("rotate")){
                        String v=String.valueOf(wd.opt(k));
                        if(!v.isEmpty()&&!"null".equals(v))
                            d.direcao+=(d.direcao.isEmpty()?"":" · ")+k+"="+v;
                    }
                }
                Log.i(TAG,"windDirection chaves: "+chaves);
            }
            if(af!=null){
                StringBuilder chaves=new StringBuilder();
                java.util.Iterator<String> it=af.keys();
                while(it.hasNext()){
                    String k=it.next(); chaves.append(k).append(' ');
                    if(k.toLowerCase().contains("angle")){
                        String v=String.valueOf(af.opt(k));
                        if(!v.isEmpty()&&!"null".equals(v)&&d.direcao.isEmpty())
                            d.direcao="angulo="+v;
                    }
                }
                Log.i(TAG,"airFlow chaves: "+chaves);
            }
            d.conhecido=true;
            // texto montado da MESMA leitura (antes chamava estado(c):
            // 2a chamada HTTP a toa, gastando cota)
            d.texto=(aparelhoNome(c).isEmpty()?"Ar":aparelhoNome(c))
                    +": "+(d.ligado?"LIGADO":"desligado")
                    +(d.modo.isEmpty()?"":", modo "+modoPt(d.modo))
                    +", alvo "+d.alvo+"°C, ambiente "+d.ambiente+"°C";
            cacheDetalhe = d;
            cacheEmMs = System.currentTimeMillis();
        } catch(Exception e){ d.texto="Estado indisponivel: "+e.getMessage(); }
        return d;
    }

    /** Lista estruturada p/ inventario (item 38): {deviceId, nome, tipo}. */
    static java.util.List<String[]> listarAparelhos(Context c) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        try {
            JSONObject r = chamar(c, "GET", "/devices", null);
            JSONArray lista = r.optJSONArray("response");
            if (lista == null) return out;
            for (int i = 0; i < lista.length(); i++) {
                JSONObject d = lista.getJSONObject(i);
                JSONObject info = d.optJSONObject("deviceInfo");
                out.add(new String[]{
                        d.optString("deviceId", ""),
                        info != null ? info.optString("alias", "") : "",
                        info != null ? info.optString("deviceType", "") : ""});
            }
        } catch (Exception e) {
            Log.i(TAG, "listarAparelhos falhou: " + e.getMessage());
        }
        return out;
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
        ConfirmacaoEstado.Resultado<String> r = ConfirmacaoEstado.executar(
                forca.toUpperCase(),
                () -> controlarUmaPropriedade(c, "airFlow", "windStrength", forca),
                () -> {
                    Detalhe d = detalhe(c, true);
                    return d.conhecido && !d.ventilador.isEmpty()
                            ? d.ventilador.toUpperCase() : null;
                },
                ConfirmacaoEstado.ESPERAS_NUVEM, null);
        return textoConfirmado(r, "Ventilador "+forca.toLowerCase()+".",
                "Pedi ventilador "+forca.toLowerCase()
                        +", mas o lido e "+String.valueOf(r.real).toLowerCase()+".");
    }
    /** Oscilacao palheta; ThinQ Connect so expoe swing on/off (sem angulo fixo). */
    static String oscilacao(Context c,boolean cimaBaixo,boolean liga){
        String[] chaves=cimaBaixo?new String[]{"windRotateUpDown","rotateUpDown"}
                                 :new String[]{"windRotateLeftRight","rotateLeftRight"};
        String rotulo=(cimaBaixo?"Palheta cima/baixo ":"Palheta esquerda/direita ")
                +(liga?"oscilando.":"parada.");
        String ultimo="";
        for(String k:chaves){
            ConfirmacaoEstado.Resultado<Boolean> r = ConfirmacaoEstado.executar(liga,
                    () -> controlarUmaPropriedade(c, "windDirection", k, liga),
                    () -> {
                        Detalhe d = detalhe(c, true);
                        if (!d.conhecido) return null;
                        return cimaBaixo ? d.oscilaCimaBaixo : d.oscilaEsqDir;
                    },
                    ConfirmacaoEstado.ESPERAS_NUVEM, null);
            if (r.desfecho == ConfirmacaoEstado.Desfecho.CONFIRMADO) return rotulo;
            if (r.desfecho == ConfirmacaoEstado.Desfecho.SEM_LEITURA)
                return "Comando de palheta enviado, sem confirmacao de leitura.";
            // FALHOU (chave nao suportada) ou DIVERGENTE: tenta a outra
            // grafia da propriedade antes de desistir.
            ultimo = textoConfirmado(r, rotulo,
                    "Pedi palheta "+(liga?"oscilando":"parada")
                            +", mas a leitura diz o contrario.");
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
        // Voz: comandos brutos em sequencia (1 propriedade por chamada)
        // e UMA leitura de confirmacao no fim — confirmar cada passo
        // deixaria a resposta lenta sem ganho.
        try {
            boolean agiu = false;
            if (desliga) {
                controlarUmaPropriedade(c, "operation",
                        "airConOperationMode", "POWER_OFF");
                agiu = true;
            } else {
                if (liga) {
                    controlarUmaPropriedade(c, "operation",
                            "airConOperationMode", "POWER_ON");
                    agiu = true;
                }
                if (modoLg != null) {
                    controlarUmaPropriedade(c, "airConJobMode",
                            "currentJobMode", modoLg);
                    agiu = true;
                }
                if (temp.find()) {
                    int g = Math.max(16, Math.min(30,
                            Integer.parseInt(temp.group(1))));
                    controlarUmaPropriedade(c, "temperature",
                            "targetTemperature", g);
                    agiu = true;
                }
            }
            if (!agiu) return estado(c);
            try { Thread.sleep(900); } catch (Exception ignored) { }
            Detalhe d = detalhe(c, true);
            return d.conhecido ? "Feito. " + d.texto
                    : "Comando enviado, sem confirmacao de leitura.";
        } catch (Exception e) {
            return "Nao deu: " + e.getMessage();
        }
    }

    // ---------- Item 1: MQTT tempo real (ThinQ Connect / AWS IoT) ----------
    //
    // Fluxo oficial (SDK thinqconnect da LG): registrar cliente MQTT,
    // gerar RSA-2048 + CSR, pedir certificado, descobrir o servidor
    // em GET /route, assinar eventos/push do aparelho e conectar
    // mqtts:8883 com certificado de cliente. MQTT e SO leitura
    // (DEVICE_STATUS/DEVICE_PUSH); comando continua REST.
    //
    // Estado honesto: codigo completo, mas DESLIGADO por padrao e
    // NUNCA testado ao vivo (Echo sem luz neste lote). Nada chama
    // iniciarMqtt() ainda; ligar so depois de prepararMqtt() passar
    // numa sessao supervisionada. Cliente MQTT minimo proprio
    // (CONNECT/SUBSCRIBE/PING/PUBLISH QoS0-1) p/ nao adicionar
    // dependencia nova ao APK. Chave privada fica nas prefs do app
    // (mesmo nivel do PAT); migrar p/ AndroidKeyStore e melhoria
    // futura anotada.
    public interface OuvinteMqtt {
        /** report parcial de estado (JSON) ou pushCode; nunca segredo. */
        void evento(String tipo, String payloadJson);
    }

    private static volatile boolean mqttAtivo = false;
    private static volatile Thread mqttThread;

    static boolean mqttRodando() {
        return mqttAtivo && mqttThread != null && mqttThread.isAlive();
    }

    /**
     * Prepara certificado+assinaturas e salva nas prefs.
     * Rodar fora da thread de UI. Devolve texto p/ tela (sem segredos).
     */
    static String prepararMqtt(Context c) {
        try {
            // 1) registra o cliente MQTT (x-client-id fixo ja existe)
            chamar(c, "POST", "/client", new JSONObject()
                    .put("type", "MQTT")
                    .put("service-code", "SVC202")
                    .put("device-type", "607")
                    .put("allowExist", true), false);
            // 2) chave + CSR CN=lg_thinq, SHA512withRSA (como o SDK)
            java.security.KeyPairGenerator kpg =
                    java.security.KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            java.security.KeyPair par = kpg.generateKeyPair();
            String csrB64 = gerarCsrBase64(par);
            JSONObject cert = chamar(c, "POST", "/client/certificate",
                    new JSONObject().put("service-code", "SVC202")
                            .put("csr", csrB64), false);
            JSONObject resp = cert.optJSONObject("response");
            String pem = resp != null ? resp.optString("certificatePem", "") : "";
            if (pem.isEmpty())
                return "MQTT: LG nao devolveu certificatePem (resposta sem "
                        + "certificado; conferir escopos do token).";
            // 3) servidor MQTT da regiao
            JSONObject rota = chamar(c, "GET", "/route", null, false);
            JSONObject rotaResp = rota.optJSONObject("response");
            String servidor = rotaResp != null
                    ? rotaResp.optString("mqttServer", "") : "";
            if (servidor.isEmpty())
                return "MQTT: GET /route sem mqttServer.";
            // 4) assina eventos (estado) e push do ar
            String id = deviceId(c);
            chamar(c, "POST", "/event/" + id + "/subscribe",
                    new JSONObject().put("expire", new JSONObject()
                            .put("unit", "HOUR").put("timer", 4464)), false);
            try {
                chamar(c, "POST", "/push/" + id + "/subscribe",
                        new JSONObject(), false);
            } catch (Exception e) {
                Log.i(TAG, "MQTT push subscribe recusado (segue sem push): "
                        + e.getMessage());
            }
            String topico = "app/clients/" + clientId(c) + "/push";
            prefs(c).edit()
                    .putString("lg_mqtt_cert_pem", pem)
                    .putString("lg_mqtt_chave_b64", Base64.encodeToString(
                            par.getPrivate().getEncoded(), Base64.NO_WRAP))
                    .putString("lg_mqtt_servidor", servidor)
                    .putString("lg_mqtt_topico", topico)
                    .apply();
            return "MQTT preparado: certificado emitido, servidor "
                    + servidor + ", eventos assinados. "
                    + "Falta iniciarMqtt() apos teste ao vivo.";
        } catch (Exception e) {
            return "MQTT nao preparou: " + e.getMessage();
        }
    }

    /** Inicia o assinante MQTT (reconecta com backoff). False = sem preparo. */
    static synchronized boolean iniciarMqtt(Context c, OuvinteMqtt ouvinte) {
        SharedPreferences p = prefs(c);
        if (p.getString("lg_mqtt_cert_pem", "").isEmpty()) return false;
        if (mqttRodando()) return true;
        mqttAtivo = true;
        final Context app = c.getApplicationContext();
        mqttThread = new Thread(() -> lacoMqtt(app, ouvinte), "ArLgMqtt");
        mqttThread.setDaemon(true);
        mqttThread.start();
        return true;
    }

    static synchronized void pararMqtt() {
        mqttAtivo = false;
        Thread t = mqttThread;
        if (t != null) t.interrupt();
    }

    private static void lacoMqtt(Context c, OuvinteMqtt ouvinte) {
        long espera = 5000;
        while (mqttAtivo) {
            try {
                sessaoMqtt(c, ouvinte);
                espera = 5000;
            } catch (Exception e) {
                Log.i(TAG, "MQTT sessao caiu: " + e.getMessage());
            }
            if (!mqttAtivo) break;
            try { Thread.sleep(espera); }
            catch (InterruptedException e) { break; }
            espera = Math.min(300000, espera * 2);
        }
        mqttAtivo = false;
    }

    private static void sessaoMqtt(Context c, OuvinteMqtt ouvinte)
            throws Exception {
        SharedPreferences p = prefs(c);
        String servidor = p.getString("lg_mqtt_servidor", "");
        String topico = p.getString("lg_mqtt_topico",
                "app/clients/" + clientId(c) + "/push");
        javax.net.ssl.SSLSocketFactory fabrica = fabricaTlsCliente(c);
        try (javax.net.ssl.SSLSocket socket =
                     (javax.net.ssl.SSLSocket) fabrica.createSocket()) {
            socket.connect(new java.net.InetSocketAddress(servidor, 8883), 15000);
            socket.startHandshake();
            java.io.OutputStream out = socket.getOutputStream();
            java.io.InputStream in = socket.getInputStream();
            out.write(pacoteConnect(clientId(c), 60));
            out.flush();
            int[] cab = lerCabecalho(in);
            if (cab[0] != 0x20) throw new Exception("sem CONNACK (tipo " + cab[0] + ")");
            byte[] connack = lerExato(in, cab[1]);
            if (connack.length < 2 || connack[1] != 0)
                throw new Exception("CONNACK recusado codigo "
                        + (connack.length < 2 ? "?" : connack[1]));
            out.write(pacoteSubscribe(1, topico, 1));
            out.flush();
            Log.i(TAG, "MQTT conectado e assinado");
            socket.setSoTimeout(45000); // < keepAlive 60: acorda p/ PINGREQ
            long ultimoEnvio = System.currentTimeMillis();
            while (mqttAtivo) {
                int[] h;
                try {
                    h = lerCabecalho(in);
                } catch (java.net.SocketTimeoutException timeout) {
                    out.write(new byte[]{(byte) 0xC0, 0x00}); // PINGREQ
                    out.flush();
                    ultimoEnvio = System.currentTimeMillis();
                    continue;
                }
                byte[] corpo = lerExato(in, h[1]);
                int tipo = h[0] & 0xF0;
                if (tipo == 0x30) { // PUBLISH
                    int qos = (h[0] >> 1) & 0x3;
                    int tamTopico = ((corpo[0] & 0xff) << 8) | (corpo[1] & 0xff);
                    int pos = 2 + tamTopico;
                    int pacoteId = 0;
                    if (qos > 0) {
                        pacoteId = ((corpo[pos] & 0xff) << 8) | (corpo[pos + 1] & 0xff);
                        pos += 2;
                    }
                    String payload = new String(corpo, pos, corpo.length - pos,
                            StandardCharsets.UTF_8);
                    if (qos == 1) {
                        out.write(new byte[]{0x40, 0x02,
                                (byte) (pacoteId >> 8), (byte) pacoteId});
                        out.flush();
                    }
                    tratarEventoMqtt(payload, ouvinte);
                }
                if (System.currentTimeMillis() - ultimoEnvio > 45000) {
                    out.write(new byte[]{(byte) 0xC0, 0x00});
                    out.flush();
                    ultimoEnvio = System.currentTimeMillis();
                }
            }
        }
    }

    private static void tratarEventoMqtt(String payload, OuvinteMqtt ouvinte) {
        try {
            JSONObject j = new JSONObject(payload);
            String tipo = j.optString("type", "");
            if ("DEVICE_STATUS".equals(tipo)) {
                invalidarCache(); // proxima leitura REST vem fresca
                Log.i(TAG, "MQTT DEVICE_STATUS recebido");
            } else {
                Log.i(TAG, "MQTT evento " + tipo);
            }
            if (ouvinte != null) ouvinte.evento(tipo, payload);
        } catch (Exception e) {
            Log.i(TAG, "MQTT payload nao-JSON ignorado");
        }
    }

    private static javax.net.ssl.SSLSocketFactory fabricaTlsCliente(Context c)
            throws Exception {
        SharedPreferences p = prefs(c);
        String pem = p.getString("lg_mqtt_cert_pem", "");
        byte[] chaveDer = Base64.decode(
                p.getString("lg_mqtt_chave_b64", ""), Base64.NO_WRAP);
        java.security.cert.CertificateFactory cf =
                java.security.cert.CertificateFactory.getInstance("X.509");
        java.security.cert.Certificate cert = cf.generateCertificate(
                new java.io.ByteArrayInputStream(
                        pem.getBytes(StandardCharsets.UTF_8)));
        java.security.PrivateKey chave = java.security.KeyFactory
                .getInstance("RSA").generatePrivate(
                        new java.security.spec.PKCS8EncodedKeySpec(chaveDer));
        java.security.KeyStore ks = java.security.KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        char[] senha = "ultron".toCharArray(); // so em memoria, nao persiste
        ks.setKeyEntry("lg", chave, senha,
                new java.security.cert.Certificate[]{cert});
        javax.net.ssl.KeyManagerFactory kmf =
                javax.net.ssl.KeyManagerFactory.getInstance(
                        javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, senha);
        javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
        // TrustManager padrao do Android (cadeia AWS IoT / Amazon Root CA)
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx.getSocketFactory();
    }

    // --- pacotes MQTT 3.1.1 (puros, testaveis seco) ---
    static byte[] pacoteConnect(String clientId, int keepAliveSeg) {
        java.io.ByteArrayOutputStream corpo = new java.io.ByteArrayOutputStream();
        escreverTextoMqtt(corpo, "MQTT");
        corpo.write(4);          // nivel 3.1.1
        corpo.write(0x02);       // clean session
        corpo.write(keepAliveSeg >> 8);
        corpo.write(keepAliveSeg & 0xff);
        escreverTextoMqtt(corpo, clientId);
        return pacoteMqtt(0x10, corpo.toByteArray());
    }

    static byte[] pacoteSubscribe(int pacoteId, String topico, int qos) {
        java.io.ByteArrayOutputStream corpo = new java.io.ByteArrayOutputStream();
        corpo.write(pacoteId >> 8);
        corpo.write(pacoteId & 0xff);
        escreverTextoMqtt(corpo, topico);
        corpo.write(qos);
        return pacoteMqtt(0x82, corpo.toByteArray());
    }

    private static void escreverTextoMqtt(java.io.ByteArrayOutputStream out,
                                          String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        out.write(b.length >> 8);
        out.write(b.length & 0xff);
        out.write(b, 0, b.length);
    }

    private static byte[] pacoteMqtt(int tipo, byte[] corpo) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(tipo);
        int n = corpo.length;
        do {
            int digito = n % 128;
            n /= 128;
            if (n > 0) digito |= 0x80;
            out.write(digito);
        } while (n > 0);
        out.write(corpo, 0, corpo.length);
        return out.toByteArray();
    }

    /** {byte de tipo+flags, remaining length} */
    private static int[] lerCabecalho(java.io.InputStream in) throws Exception {
        int tipo = in.read();
        if (tipo < 0) throw new java.io.EOFException("MQTT fechou");
        int multiplicador = 1, tamanho = 0, digito;
        do {
            digito = in.read();
            if (digito < 0) throw new java.io.EOFException("MQTT fechou");
            tamanho += (digito & 0x7f) * multiplicador;
            multiplicador *= 128;
            if (multiplicador > 128 * 128 * 128)
                throw new Exception("MQTT remaining length invalido");
        } while ((digito & 0x80) != 0);
        return new int[]{tipo, tamanho};
    }

    private static byte[] lerExato(java.io.InputStream in, int n)
            throws Exception {
        byte[] b = new byte[n];
        int lidos = 0;
        while (lidos < n) {
            int r = in.read(b, lidos, n - lidos);
            if (r < 0) throw new java.io.EOFException("MQTT fechou no meio");
            lidos += r;
        }
        return b;
    }

    // --- CSR PKCS#10 minimo (DER proprio; Android sem BouncyCastle) ---
    /** CSR base64 sem cabecalho PEM, CN=lg_thinq, SHA512withRSA. */
    static String gerarCsrBase64(java.security.KeyPair par) throws Exception {
        // CertificationRequestInfo ::= SEQUENCE { version 0, subject
        // Name (CN=lg_thinq), subjectPublicKeyInfo, attributes [0] }
        byte[] cn = derTlv(0x0C, "lg_thinq".getBytes(StandardCharsets.UTF_8));
        byte[] atv = derTlv(0x30, concatenar(
                derTlv(0x06, new byte[]{0x55, 0x04, 0x03}), cn)); // OID 2.5.4.3
        byte[] nome = derTlv(0x30, derTlv(0x31, atv));
        byte[] info = derTlv(0x30, concatenar(
                derTlv(0x02, new byte[]{0}), nome,
                par.getPublic().getEncoded(), // SPKI ja e DER completo
                new byte[]{(byte) 0xA0, 0x00}));
        java.security.Signature sig =
                java.security.Signature.getInstance("SHA512withRSA");
        sig.initSign(par.getPrivate());
        sig.update(info);
        byte[] assinatura = sig.sign();
        // AlgorithmIdentifier sha512WithRSAEncryption 1.2.840.113549.1.1.13
        byte[] algoritmo = derTlv(0x30, concatenar(
                derTlv(0x06, new byte[]{0x2A, (byte) 0x86, 0x48, (byte) 0x86,
                        (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0D}),
                derTlv(0x05, new byte[0])));
        byte[] bitString = new byte[assinatura.length + 1];
        System.arraycopy(assinatura, 0, bitString, 1, assinatura.length);
        byte[] csr = derTlv(0x30, concatenar(info, algoritmo,
                derTlv(0x03, bitString)));
        return Base64.encodeToString(csr, Base64.NO_WRAP);
    }

    private static byte[] derTlv(int tag, byte[] valor) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(tag);
        if (valor.length < 128) {
            out.write(valor.length);
        } else if (valor.length < 256) {
            out.write(0x81);
            out.write(valor.length);
        } else {
            out.write(0x82);
            out.write(valor.length >> 8);
            out.write(valor.length & 0xff);
        }
        out.write(valor, 0, valor.length);
        return out.toByteArray();
    }

    private static byte[] concatenar(byte[]... partes) {
        int total = 0;
        for (byte[] p : partes) total += p.length;
        byte[] out = new byte[total];
        int pos = 0;
        for (byte[] p : partes) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }
}
