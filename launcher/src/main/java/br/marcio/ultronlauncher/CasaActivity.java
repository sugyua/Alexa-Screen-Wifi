package br.marcio.ultronlauncher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONObject;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Scanner;

/**
 * Painel contextual modelo 3 (escolha do Marcio 29/12): repouso
 * rosto/relogio/clima a esquerda, favoritos laterais a direita.
 * Toque = ON/OFF ou abrir; SEGURAR = detalhe do dispositivo
 * (luz intensidade+cor, ar alvo+ventilador+palheta, PC, presenca...).
 * Spotify toque = musicas curtidas. Configuracao (QR/token) abaixo.
 */
public class CasaActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView estado, resultado, tempAlvo, relogio, dataClima, linhaQuarto;
    private Button favQuarto, favBanheiro, favAr, favPc, favSpotify;
    private FrameLayout detalheOverlay;
    private LinearLayout detalheCaixa;
    private TextView detalheTitulo, detalheStatus;
    private Button fecharBtn;
    private boolean arLigado=false, arConhecido=false, pcLigado=false;
    private String arAlvo="22", arAmb="?";
    private EditText campoToken;
    private CheckBox apagarToken;
    private boolean vivo=true;
    private final DetalhePopup.Vigia vigiaPopup=new DetalhePopup.Vigia(); // item 24
    private int graus=22;

    private SharedPreferences prefs(){return getSharedPreferences("ultron",MODE_PRIVATE);}

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        MainActivity.imersivo(this);
        Brilho.aplicarJanela(this);

        LinearLayout raiz=new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setBackgroundColor(Color.BLACK);

        // ===== contextual (800px, modelo 3) =====
        LinearLayout ctx=new LinearLayout(this);
        ctx.setOrientation(LinearLayout.HORIZONTAL);
        ctx.setPadding(40,16,32,16);

        LinearLayout esq=new LinearLayout(this);
        esq.setOrientation(LinearLayout.VERTICAL);
        RostoView rosto=new RostoView(this);
        esq.addView(rosto,new LinearLayout.LayoutParams(-1,330));
        relogio=texto("--:--",58,Color.WHITE,true);
        esq.addView(relogio);
        dataClima=texto("",24,MainActivity.CINZA,false);
        dataClima.setOnClickListener(v->DetalhePopup.mostrar(this,"🌦️ Penha — 5 dias",
            (Clima5.alertaCache(this).isEmpty()?"":Clima5.alertaCache(this)+"\n")
            +Clima5.resumoCache(this),null,null)); // itens 42+24
        esq.addView(dataClima);
        linhaQuarto=texto("",24,Color.parseColor("#FF8A80"),false);
        esq.addView(linhaQuarto);
        LinearLayout chips=linha();
        chips.addView(chip("📷 Presença",v->detalhePresenca()));
        chips.addView(chip("🖵 4ª tela",v->abrirQuarta()));
        chips.addView(chip("🐱 Gatos",v->{Intent i=new Intent(this,PainelActivity.class);
            i.putExtra("aba","camera");startActivity(i);}));
        chips.addView(chip("⚙ Config ↓",v->resultado.setText("Configuração abaixo: role a tela ↓")));
        esq.addView(chips);
        ctx.addView(esq,new LinearLayout.LayoutParams(0,768,1f));

        LinearLayout favs=new LinearLayout(this);
        favs.setOrientation(LinearLayout.VERTICAL);
        favs.setPadding(28,0,0,0);
        favQuarto=favorito("💡  Quarto","…");
        favQuarto.setOnClickListener(v->alternar("quarto"));
        favQuarto.setOnLongClickListener(v->{detalheLuz("quarto");return true;});
        favs.addView(favQuarto);
        favBanheiro=favorito("💡  Banheiro","…");
        favBanheiro.setOnClickListener(v->alternar("banheiro"));
        favBanheiro.setOnLongClickListener(v->{detalheLuz("banheiro");return true;});
        favs.addView(favBanheiro);
        favAr=favorito("❄  Ar","…");
        favAr.setOnClickListener(v->{ if(!arConhecido){atualizarEstado();return;}
            emRede(()->arLigado?ArLg.desligar(this):ArLg.ligar(this)); });
        favAr.setOnLongClickListener(v->{detalheAr();return true;});
        favs.addView(favAr);
        favPc=favorito("🖥  PC","…");
        favPc.setOnClickListener(v->{ if(pcLigado) startActivity(new Intent(this,PcActivity.class));
            else emRede(()->PcControl.ligar(this)); });
        favPc.setOnLongClickListener(v->{detalhePc();return true;});
        favs.addView(favPc);
        favSpotify=favorito("🎵  Spotify","músicas curtidas");
        favSpotify.setTextSize(18); favSpotify.setMaxLines(4);
        favSpotify.setEllipsize(android.text.TextUtils.TruncateAt.END);
        favSpotify.setOnClickListener(v->abrirCurtidas());
        favSpotify.setOnLongClickListener(v->{detalheSpotify();return true;}); // itens 23/24/44
        favs.addView(favSpotify);
        reordenarFavoritos(favs); // item 23
        ctx.addView(favs,new LinearLayout.LayoutParams(370,768));
        raiz.addView(ctx,new LinearLayout.LayoutParams(-1,800));

        estado=texto("",20,Color.WHITE,false); raiz.addView(estado);
        resultado=texto("Toque liga/desliga · segure um favorito p/ detalhes",19,MainActivity.CINZA,false);
        raiz.addView(resultado);
        LinearLayout pad=new LinearLayout(this); pad.setPadding(48,0,48,20);
        pad.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(pad);
        // config abaixo (QR/token/modos) reaproveita 'raiz' via troca temporaria
        LinearLayout raizOrig=raiz; raiz=pad;
        raiz.addView(texto("❄ Ar LG", 30, MainActivity.VERMELHO, true));

        // QR + passos lado a lado
        LinearLayout topo = new LinearLayout(this);
        topo.setOrientation(LinearLayout.HORIZONTAL);
        ImageView qr = new ImageView(this);
        try (InputStream in = getAssets().open("qr-lg.png")) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            qr.setImageBitmap(bmp);
        } catch (Exception e) {
            android.util.Log.i(ArLg.TAG, "qr asset falhou: " + e);
        }
        qr.setBackgroundColor(Color.WHITE);
        qr.setPadding(16, 16, 16, 16);
        topo.addView(qr, new LinearLayout.LayoutParams(430, 430));
        LinearLayout passos = new LinearLayout(this);
        passos.setOrientation(LinearLayout.VERTICAL);
        passos.setPadding(36, 0, 0, 0);
        passos.addView(texto(
                "1. Escaneia o QR com o celular\n"
                + "   (connect-pat.lgthinq.com)\n"
                + "2. Loga com a conta LG do app ThinQ\n"
                + "   (conta LG nativa; login Google/\n"
                + "   Facebook pode nao gerar token)\n"
                + "3. ADD NEW TOKEN, nome \"Ultron\",\n"
                + "   marca TODOS os escopos\n"
                + "4. CREATE TOKEN e copia o token\n"
                + "   (comeca com thinqpat_)\n"
                + "5. Cola o token aqui embaixo e\n"
                + "   toca SALVAR + TESTAR",
                25, Color.WHITE, false));
        topo.addView(passos);
        raiz.addView(topo);

        boolean tem = ArLg.temToken(this);
        campoToken = new EditText(this);
        campoToken.setHint(tem
                ? "Token LG configurado (vazio = manter)"
                : "Token LG (cole aqui uma vez)");
        campoToken.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        campoToken.setTextColor(Color.WHITE);
        campoToken.setHintTextColor(MainActivity.CINZA);
        campoToken.setTextSize(22);
        raiz.addView(campoToken);
        apagarToken = new CheckBox(this);
        apagarToken.setText("Apagar o token LG desta Echo");
        apagarToken.setTextColor(Color.WHITE);
        apagarToken.setTextSize(20);
        apagarToken.setVisibility(tem ? CheckBox.VISIBLE : CheckBox.GONE);
        raiz.addView(apagarToken);

        LinearLayout linha1 = linha();
        Button salvar = botao("SALVAR TOKEN");
        salvar.setOnClickListener(v -> salvar());
        linha1.addView(salvar);
        Button testar = botao("TESTAR CONEXÃO");
        testar.setOnClickListener(v -> emRede(() -> ArLg.testarEListar(this)));
        linha1.addView(testar);
        Button verEstado = botao("VER ESTADO");
        verEstado.setOnClickListener(v -> emRede(() -> ArLg.estado(this)));
        linha1.addView(verEstado);
        raiz.addView(linha1);

        LinearLayout linha2 = linha();
        Button ligar = botao("LIGAR AR");
        ligar.setOnClickListener(v -> emRede(() -> ArLg.ligar(this)));
        linha2.addView(ligar);
        Button desligar = botao("DESLIGAR AR");
        desligar.setOnClickListener(v -> emRede(() -> ArLg.desligar(this)));
        linha2.addView(desligar);
        Button menos = botao("−");
        menos.setOnClickListener(v -> { graus = Math.max(16, graus - 1);
                tempAlvo.setText(graus + "°C"); });
        linha2.addView(menos);
        tempAlvo = texto(graus + "°C", 30, Color.WHITE, true);
        tempAlvo.setGravity(Gravity.CENTER);
        linha2.addView(tempAlvo, new LinearLayout.LayoutParams(150, 92));
        Button mais = botao("+");
        mais.setOnClickListener(v -> { graus = Math.min(30, graus + 1);
                tempAlvo.setText(graus + "°C"); });
        linha2.addView(mais);
        Button aplicar = botao("APLICAR °C");
        aplicar.setOnClickListener(v ->
                emRede(() -> ArLg.temperatura(this, graus)));
        linha2.addView(aplicar);
        raiz.addView(linha2);

        LinearLayout linha3 = linha();
        String[][] modos = {{"FRIO", "COOL"}, {"SECO", "AIR_DRY"},
                {"VENTILADOR", "FAN"}, {"AUTO", "AUTO"},
                {"QUENTE", "HEAT"}};
        for (String[] par : modos) {
            Button btn = botao(par[0]);
            btn.setOnClickListener(v -> emRede(() -> ArLg.modo(this, par[1])));
            linha3.addView(btn);
        }
        raiz.addView(linha3);

        LinearLayout linhaLamp = linha();
        Button lampadas = botao("💡 LÂMPADAS TUYA");
        lampadas.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, LampadasActivity.class)));
        linhaLamp.addView(lampadas);
        raiz.addView(linhaLamp);
        raiz.addView(texto("Voz: \"liga o ar\", \"desliga o ar\", "
                + "\"ar em 22 graus\", \"apaga a luz do quarto\".",
                20, MainActivity.CINZA, false));

        raiz.addView(PainelExtras.criar(this)); // itens 21/22/26/28/29/42
        LinearLayout rodape = linha();
        Button voltar = botao("< INICIO");
        voltar.setOnClickListener(v -> finish());
        rodape.addView(voltar);
        raiz.addView(rodape);


        raiz=raizOrig;
        ScrollView rolagem=new ScrollView(this);
        rolagem.addView(raiz);
        FrameLayout moldura=new FrameLayout(this);
        moldura.setBackgroundColor(Color.BLACK);
        moldura.addView(rolagem,new FrameLayout.LayoutParams(-1,-1));
        // overlay de detalhe (segurar favorito)
        detalheOverlay=new FrameLayout(this);
        detalheOverlay.setBackgroundColor(Color.parseColor("#CC000000"));
        detalheOverlay.setVisibility(View.GONE);
        detalheOverlay.setOnClickListener(v->fecharDetalhe());
        LinearLayout painel=new LinearLayout(this);
        painel.setOrientation(LinearLayout.VERTICAL);
        painel.setPadding(44,20,44,16);
        GradientDrawable fundo=new GradientDrawable();
        fundo.setColor(Color.parseColor("#16161C")); fundo.setCornerRadius(28f);
        fundo.setStroke(2,MainActivity.VERMELHO);
        painel.setBackground(fundo);
        painel.setOnClickListener(v->{});
        detalheTitulo=texto("",36,Color.WHITE,true); painel.addView(detalheTitulo);
        detalheStatus=texto("",22,MainActivity.CINZA,false); painel.addView(detalheStatus);
        detalheCaixa=new LinearLayout(this);
        detalheCaixa.setOrientation(LinearLayout.VERTICAL);
        painel.addView(detalheCaixa);
        Button fechar=botao("FECHAR"); fecharBtn=fechar;
        LinearLayout.LayoutParams lf=new LinearLayout.LayoutParams(0,54,1f);
        lf.setMargins(6,4,6,0); fechar.setLayoutParams(lf);
        fechar.setOnClickListener(v->fecharDetalhe());
        painel.addView(fechar);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(900,-2);
        lp.gravity=Gravity.CENTER;
        detalheOverlay.addView(painel,lp);
        moldura.addView(detalheOverlay,new FrameLayout.LayoutParams(-1,-1));
        setContentView(moldura);
        tiqueRelogio();
        buscarClima();
        atualizarEstado();
        String det=getIntent()!=null?getIntent().getStringExtra("detalhe"):null;
        if("quarto".equals(det)||"banheiro".equals(det))
            handler.postDelayed(()->detalheLuz(det),1200);
        else if("ar".equals(det)) handler.postDelayed(this::detalheAr,1200);
        else if("pc".equals(det)) handler.postDelayed(this::detalhePc,1200);
    }

    @Override protected void onDestroy(){vivo=false;super.onDestroy();}
    @Override public void onBackPressed(){
        if(detalheOverlay.getVisibility()==View.VISIBLE)fecharDetalhe();
        else super.onBackPressed();
    }

    private void tiqueRelogio(){
        if(!vivo)return;
        relogio.setText(new SimpleDateFormat("HH:mm",Locale.ROOT).format(new Date()));
        handler.postDelayed(this::tiqueRelogio,10000);
    }
    private void buscarClima(){
        new Thread(()->{
            String r;
            try{
                String url="https://api.open-meteo.com/v1/forecast?latitude=-22.841"
                    +"&longitude=-43.277&current=temperature_2m,weather_code,is_day"
                    +"&timezone=America%2FSao_Paulo";
                HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
                c.setConnectTimeout(8000);c.setReadTimeout(8000);
                String corpo=new Scanner(c.getInputStream(),"UTF-8").useDelimiter("\\A").next();
                JSONObject atual=new JSONObject(corpo).getJSONObject("current");
                String dia=new SimpleDateFormat("EEEE, d 'de' MMMM",new Locale("pt","BR")).format(new Date());
                r=dia+" · Penha "+Math.round(atual.getDouble("temperature_2m"))+"° "
                    +MainActivity.condicaoTempo(atual.getInt("weather_code"),
                        atual.optInt("is_day",1)==1).replaceAll("^\\S+ ","");
            }catch(Exception e){
                r=new SimpleDateFormat("EEEE, d 'de' MMMM",new Locale("pt","BR")).format(new Date())
                    +" · clima indisponível";
            }
            final String fr=r;
            handler.post(()->{if(vivo)dataClima.setText(fr);});
        }).start();
    }

    private Button favorito(String nome,String sub){
        Button btn=new Button(this);
        btn.setText(nome+"\n"+sub);
        btn.setTextColor(Color.WHITE); btn.setTextSize(25);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        btn.setPadding(34,0,20,0); btn.setAllCaps(false);
        btn.setBackground(fundoFav(false));
        btn.setMinHeight(0); btn.setMinimumHeight(0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,124);
        lp.setMargins(0,5,0,5); btn.setLayoutParams(lp);
        return btn;
    }
    private GradientDrawable fundoFav(boolean ligado){
        GradientDrawable g=new GradientDrawable();
        g.setColor(Color.parseColor(ligado?"#4A0E0E":"#1C1C22"));
        g.setCornerRadius(26f);
        g.setStroke(ligado?3:1,ligado?MainActivity.VERMELHO:Color.parseColor("#33333D"));
        return g;
    }
    private Button chip(String t,View.OnClickListener acao){
        Button btn=new Button(this);
        btn.setText(t); btn.setTextColor(Color.WHITE); btn.setTextSize(20);
        btn.setAllCaps(false); btn.setBackground(fundoFav(false));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,64,1f);
        lp.setMargins(5,8,5,0); btn.setLayoutParams(lp);
        btn.setOnClickListener(acao);
        return btn;
    }
    private void pintarFav(Button btn,String nome,String sub,boolean ligado){
        btn.setText(nome+"\n"+sub);
        btn.setBackground(fundoFav(ligado));
    }

    private void abrirQuarta(){
        Intent i=getPackageManager().getLaunchIntentForPackage("ph.spacedesk.beta");
        if(i!=null)startActivity(i); else resultado.setText("spacedesk não instalado.");
    }
    private void abrirCurtidas(){
        // deep link oficial: colecao de musicas curtidas
        try{
            Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse("spotify:collection:tracks"));
            i.setPackage("com.spotify.music");
            startActivity(i);
            resultado.setText("Spotify: músicas curtidas.");
        }catch(Exception e){
            Intent i=getPackageManager().getLaunchIntentForPackage("com.spotify.music");
            if(i!=null){startActivity(i);resultado.setText("Spotify aberto (curtidas nao abriram direto).");}
            else resultado.setText("Spotify não instalado.");
        }
    }

    // ---------- detalhes (segurar) ----------
    private String detalheId=null; // favorito aberto (item 23)
    private void abrirDetalhe(String titulo){
        detalheTitulo.setText(titulo);
        detalheStatus.setText("…");
        detalheCaixa.removeAllViews();
        detalheOverlay.setVisibility(View.VISIBLE);
        if(fecharBtn!=null)fecharBtn.setVisibility(View.VISIBLE);
        vigiaPopup.abriu(this::fecharDetalhe); // item 24: fecha sozinho 90s
        if(detalheId!=null){ // item 23: subir/descer, discreto no fim
            final String idOrdem=detalheId;
            LinearLayout ord=linha(); ord.setPadding(0,2,0,0);
            Button sobe=detalheBotao("↑ favorito",v->{
                Favoritos.moverESalvar(this,idOrdem,-1);recriarFavoritos();});
            Button desce=detalheBotao("↓ favorito",v->{
                Favoritos.moverESalvar(this,idOrdem,1);recriarFavoritos();});
            for(Button b:new Button[]{sobe,desce}){
                b.setTextSize(15); b.setAlpha(0.55f);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,46,1f);
                lp.setMargins(6,2,6,2); b.setLayoutParams(lp); ord.addView(b);
            }
            Button fechar2=detalheBotao("FECHAR",v->fecharDetalhe()); fechar2.setTextSize(16); fechar2.setPadding(0,0,0,0);
            LinearLayout.LayoutParams lf2=new LinearLayout.LayoutParams(0,46,1f);
            lf2.setMargins(6,2,6,2); fechar2.setLayoutParams(lf2);
            ord.addView(fechar2);
            if(fecharBtn!=null)fecharBtn.setVisibility(View.GONE);
            // conteudo do detalhe entra sincrono depois: post = fim
            handler.post(()->{ if(detalheOverlay.getVisibility()==View.VISIBLE)
                detalheCaixa.addView(ord); });
        }
    }
    private void fecharDetalhe(){vigiaPopup.fechou();detalheId=null;
        detalheOverlay.setVisibility(View.GONE);atualizarEstado();}
    private LinearLayout favsCaixa=null;
    private void reordenarFavoritos(LinearLayout favs){
        favsCaixa=favs;
        java.util.Map<String,Button> mapa=new java.util.HashMap<>();
        mapa.put("quarto",favQuarto);mapa.put("banheiro",favBanheiro);
        mapa.put("ar",favAr);mapa.put("pc",favPc);mapa.put("spotify",favSpotify);
        favs.removeAllViews();
        for(String id:Favoritos.ordem(this)) favs.addView(mapa.get(id));
    }
    private void recriarFavoritos(){ if(favsCaixa!=null) reordenarFavoritos(favsCaixa);
        resultado.setText("Ordem dos favoritos salva."); }
    private Button detalheBotao(String t,View.OnClickListener acao){
        Button btn=botao(t); btn.setOnClickListener(acao); return btn;
    }

    /** Botao aceso forte = estado atual; apagado = opcao disponivel. */
    private void aceso(Button btn,boolean atual){
        GradientDrawable g=new GradientDrawable();
        g.setColor(Color.parseColor(atual?"#B71C1C":"#1C1C22"));
        g.setCornerRadius(22f);
        g.setStroke(atual?4:1,atual?Color.parseColor("#FF5252")
            :Color.parseColor("#33333D"));
        btn.setBackground(g);
        btn.setTextColor(atual?Color.WHITE:MainActivity.CINZA);
        btn.setTypeface(atual?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
    }
    private void detalheLuz(String comodo){
        detalheId=comodo; abrirDetalhe("💡 Luz do "+comodo);
        LinearLayout fila=linha();
        fila.addView(detalheBotao("ON/OFF",v->alternar(comodo)));
        fila.addView(detalheBotao("BRANCO",v->emDetalhe(()->LampadasTuya.branco(this,comodo))));
        detalheCaixa.addView(fila);
        detalheCaixa.addView(texto("Intensidade",22,Color.WHITE,true));
        SeekBar seek=new SeekBar(this);
        seek.setMax(100); seek.setProgress(100);
        TextView pct=texto("100%",22,MainActivity.CINZA,false);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean u){pct.setText(Math.max(1,p)+"%");}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){
                int p=Math.max(1,s.getProgress());
                emDetalhe(()->LampadasTuya.brilho(CasaActivity.this,comodo,p));}
        });
        detalheCaixa.addView(seek); detalheCaixa.addView(pct);
        detalheCaixa.addView(texto("Cor",22,Color.WHITE,true));
        String[][] cores={{"VERMELHO","0"},{"LARANJA","30"},{"AMARELO","55"},
            {"VERDE","120"},{"CIANO","185"},{"AZUL","240"},{"ROXO","280"},{"ROSA","325"}};
        LinearLayout c1=linha(),c2=linha();
        for(int i=0;i<cores.length;i++){
            final int matiz=Integer.parseInt(cores[i][1]);
            Button btn=detalheBotao(cores[i][0],
                v->emDetalhe(()->LampadasTuya.corMatiz(this,comodo,matiz)));
            (i<4?c1:c2).addView(btn);
        }
        detalheCaixa.addView(c1); detalheCaixa.addView(c2);
        new Thread(()->{
            JSONObject dps=LampadasTuya.dps(this,comodo);
            String r=LampadasTuya.estado(this,comodo);
            handler.post(()->{ if(!vivo)return;
                detalheStatus.setText(r);
                if(dps!=null&&dps.has("22")){
                    int p=Math.round(dps.optInt("22",1000)/10f);
                    seek.setProgress(p); pct.setText(p+"%"); }});
        }).start();
    }

    private void detalheAr(){
        detalheId="ar"; abrirDetalhe("❄ Ar-condicionado");
        // linha principal: − [ 18° grande ] + APLICAR ON/OFF
        LinearLayout fila=linha();
        TextView grande=texto(graus+"°",50,Color.WHITE,true);
        grande.setGravity(Gravity.CENTER); grande.setPadding(0,0,0,0);
        Button menos=detalheBotao("−",v->{graus=Math.max(16,graus-1);
            grande.setText(graus+"°");
            detalheStatus.setText("Alvo "+graus+"°C — toque APLICAR");});
        menos.setTextSize(28); menos.setPadding(0,0,0,0);
        Button mais=detalheBotao("+",v->{graus=Math.min(30,graus+1);
            grande.setText(graus+"°");
            detalheStatus.setText("Alvo "+graus+"°C — toque APLICAR");});
        mais.setTextSize(28); mais.setPadding(0,0,0,0);
        fila.addView(menos);
        LinearLayout.LayoutParams lg=new LinearLayout.LayoutParams(0,76,1.2f);
        fila.addView(grande,lg);
        fila.addView(mais);
        fila.addView(detalheBotao("APLICAR",v->emDetalhe(
            ()->ArLg.temperatura(this,graus))));
        Button onOff=detalheBotao("ON/OFF",v->emDetalhe(
            ()->arLigado?ArLg.desligar(this):ArLg.ligar(this)));
        fila.addView(onOff);
        detalheCaixa.addView(fila);
        detalheCaixa.addView(texto("Força do ventilador",22,Color.WHITE,true));
        LinearLayout vent=linha();
        String[][] forcas={{"AUTO","AUTO"},{"FRACO","LOW"},{"MÉDIO","MID"},
            {"FORTE","HIGH"},{"TURBO","POWER"}};
        java.util.Map<String,Button> ventBtns=new java.util.HashMap<>();
        for(String[] f:forcas){
            Button b=detalheBotao(f[0],v->{
                for(Button x:ventBtns.values())aceso(x,false); aceso((Button)v,true);
                emDetalhe(()->ArLg.ventilador(this,f[1]));});
            aceso(b,false); ventBtns.put(f[1],b); vent.addView(b);
        }
        detalheCaixa.addView(vent);
        TextView palTitulo=texto("Palheta",22,Color.WHITE,true);
        detalheCaixa.addView(palTitulo);
        LinearLayout pal=linha();
        Button palCbOsc=detalheBotao("↕ OSCILAR",v->emDetalhe(()->ArLg.oscilacao(this,true,true)));
        Button palCbPar=detalheBotao("↕ PARAR",v->emDetalhe(()->ArLg.oscilacao(this,true,false)));
        for(Button b:new Button[]{palCbOsc,palCbPar}){aceso(b,false);pal.addView(b);}
        detalheCaixa.addView(pal);
        LinearLayout modos=linha();
        String[][] mm={{"FRIO","COOL"},{"SECO","AIR_DRY"},{"VENT.","FAN"},{"AUTO","AUTO"},{"QUENTE","HEAT"}};
        java.util.Map<String,Button> modoBtns=new java.util.HashMap<>();
        for(String[] m:mm){
            Button b=detalheBotao(m[0],v->emDetalhe(()->ArLg.modo(this,m[1])));
            aceso(b,false); modoBtns.put(m[1],b); modos.addView(b);
        }
        detalheCaixa.addView(modos);
        for(int i=0;i<detalheCaixa.getChildCount();i++){
            View f=detalheCaixa.getChildAt(i);
            if(f instanceof LinearLayout){
                LinearLayout ll=(LinearLayout)f; ll.setPadding(0,3,0,3);
                for(int j=0;j<ll.getChildCount();j++){
                    View b=ll.getChildAt(j);
                    if(b instanceof Button){
                        LinearLayout.LayoutParams lp=
                            (LinearLayout.LayoutParams)b.getLayoutParams();
                        lp.height=56; b.setLayoutParams(lp);
                    }
                }
            }
        }
        new Thread(()->{
            ArLg.Detalhe d=ArLg.detalhe(this);
            handler.post(()->{ if(!vivo)return;
                arLigado=d.ligado; arConhecido=d.conhecido;
                try{graus=Integer.parseInt(d.alvo.replaceAll("[^0-9]",""));
                    grande.setText(graus+"°");}catch(Exception ignored){}
                // temp do quarto ao lado do nome
                detalheTitulo.setText("❄ Ar-condicionado"
                    +("?".equals(d.ambiente)?"":"  ·  quarto "+d.ambiente+"°"));
                aceso(onOff,d.conhecido&&d.ligado);
                onOff.setText(d.conhecido?(d.ligado?"ON":"OFF"):"ON/OFF");
                // ventilador atual aceso forte (LOW/MID/HIGH/POWER/AUTO;
                // alguns modelos devolvem SLOW=FRACO)
                String ventAtual=d.ventilador.toUpperCase();
                if("SLOW".equals(ventAtual))ventAtual="LOW";
                for(java.util.Map.Entry<String,Button> e:ventBtns.entrySet())
                    aceso(e.getValue(),e.getKey().equals(ventAtual));
                for(java.util.Map.Entry<String,Button> e:modoBtns.entrySet())
                    aceso(e.getValue(),e.getKey().equals(d.modo.toUpperCase()));
                // palheta: direcao exata se a API expor; senao estado
                // real oscilando/parada aceso (swing e o que a LG libera)
                if(!d.direcao.isEmpty())
                    palTitulo.setText("Palheta — "+d.direcao);
                else if(d.oscilaCimaBaixo!=null||d.oscilaEsqDir!=null)
                    palTitulo.setText("Palheta (a LG só libera oscilando/parada, sem ângulo)");
                if(d.oscilaCimaBaixo!=null){
                    aceso(palCbOsc,d.oscilaCimaBaixo);
                    aceso(palCbPar,!d.oscilaCimaBaixo);
                }
                detalheStatus.setText(d.texto);});
        }).start();
    }

    private void detalhePc(){
        detalheId="pc"; abrirDetalhe("🖥 PC");
        detalheStatus.setText(pcLigado?"PC ligado.":"PC desligado (ou sem resposta).");
        LinearLayout fila=linha();
        fila.addView(detalheBotao("LIGAR (WoL)",v->emDetalhe(()->PcControl.ligar(this))));
        fila.addView(detalheBotao("CONFIG / DESLIGAR",
            v->{fecharDetalhe();startActivity(new Intent(this,PcActivity.class));}));
        fila.addView(detalheBotao("QUARTA TELA",v->{fecharDetalhe();abrirQuarta();}));
        detalheCaixa.addView(fila);
    }
    private void detalheSpotify(){
        detalheId="spotify"; abrirDetalhe("🎵 Spotify");
        detalheStatus.setText(MidiaListener.titulo.isEmpty()
            ?"Nada tocando.":"Tocando: "+MidiaListener.titulo
            +" — "+MidiaListener.artista);
        LinearLayout fila=linha();
        fila.addView(detalheBotao("MÚSICA",v->{fecharDetalhe();
            startActivity(new Intent(this,MusicaActivity.class));}));
        fila.addView(detalheBotao("CURTIDAS",v->SpotifyCapa.abrirCurtidas(this)));
        fila.addView(detalheBotao("FILA",v->SpotifyCapa.abrirFila(this)));
        detalheCaixa.addView(fila);
    }
    private void detalhePresenca(){
        detalheId=null; abrirDetalhe("📷 Presença");
        detalheStatus.setText(PresencaService.ligada(this)
            ?"Vigiando pela câmera (nada gravado).":"Desligada (padrão privacidade).");
        LinearLayout fila=linha();
        fila.addView(detalheBotao(PresencaService.ligada(this)?"DESLIGAR":"LIGAR",v->{
            boolean l=PresencaService.ligada(this);
            PresencaService.enviar(this,l?PresencaService.ACAO_DESLIGAR:PresencaService.ACAO_LIGAR);
            handler.postDelayed(this::detalhePresenca,800);}));
        fila.addView(detalheBotao("GATOS / CÂMERA",v->{fecharDetalhe();
            Intent i=new Intent(this,PainelActivity.class);
            i.putExtra("aba","camera");startActivity(i);}));
        detalheCaixa.addView(fila);
    }

    private interface Acao{String run();}
    private void emDetalhe(Acao acao){
        detalheStatus.setText("…");
        new Thread(()->{ String r=acao.run();
            handler.post(()->{if(vivo){detalheStatus.setText(r);atualizarEstado();}});}).start();
    }
    private void emRede(Acao acao){
        resultado.setText("…");
        new Thread(()->{ String r=acao.run();
            handler.post(()->{if(vivo){resultado.setText(r);atualizarEstado();}});}).start();
    }

    private void salvar(){
        SharedPreferences.Editor ed=prefs().edit();
        String token=campoToken.getText().toString().trim();
        if(apagarToken.isChecked()){
            ed.remove("lg_token").remove("lg_device_id").remove("lg_aparelho_nome");
            resultado.setText("Token apagado.");
        }else if(!token.isEmpty()){
            ed.putString("lg_token",token);
            resultado.setText("Token salvo. Tocando TESTAR sozinho…");
            ed.apply(); emRede(()->ArLg.testarEListar(this)); atualizarEstado(); return;
        }else resultado.setText("Nada pra salvar (campo vazio).");
        ed.apply(); atualizarEstado();
    }

    private void alternar(String comodo){
        new Thread(()->{
            Boolean atual=LampadasTuya.estadoLigada(this,comodo);
            boolean destino=atual==null||!atual;
            LampadasTuya.ligar(this,comodo,destino);
            try{Thread.sleep(700);}catch(Exception ignored){}
            String r=LampadasTuya.estado(this,comodo);
            handler.post(()->{if(vivo){resultado.setText(r);
                if(detalheOverlay.getVisibility()==View.VISIBLE)detalheStatus.setText(r);
                atualizarEstado();}});
        }).start();
    }

    private void atualizarEstado(){
        new Thread(()->{
            Boolean lq=LampadasTuya.estadoLigada(this,"quarto");
            Boolean lb=LampadasTuya.estadoLigada(this,"banheiro");
            Automacoes.tique(this); // item 21 (1x/min, so se regra ligada)
            boolean pc=PcControl.pcLigado(this);
            ArLg.Detalhe d=ArLg.temToken(this)?ArLg.detalhe(this):null;
            handler.post(()->{ if(!vivo)return;
                pintarFav(favQuarto,"💡  Quarto",lq==null?"?":lq?"ON":"OFF",lq!=null&&lq);
                pintarFav(favBanheiro,"💡  Banheiro",lb==null?"?":lb?"ON":"OFF",lb!=null&&lb);
                pcLigado=pc;
                pintarFav(favPc,"🖥  PC",pc?"ON":"OFF",pc);
                String titulo=MidiaListener.titulo;
                boolean yt="YouTube".equals(MidiaListener.fonte);
                pintarFav(favSpotify,yt?"▶  YouTube":"🎵  Spotify",
                    titulo!=null&&!titulo.isEmpty()
                        ?(titulo.length()>42?titulo.substring(0,40)+"…":titulo)
                            +(MidiaListener.artista.isEmpty()?"":"\n"+MidiaListener.artista)
                        :"músicas curtidas",
                    titulo!=null&&!titulo.isEmpty());
                if(d==null){
                    pintarFav(favAr,"❄  Ar","sem token",false);
                    estado.setText("Ar LG: sem token ainda — role p/ baixo e escaneia o QR");
                    linhaQuarto.setText("");
                }else{
                    arLigado=d.ligado; arConhecido=d.conhecido;
                    double tempHist; try{tempHist=Double.parseDouble(
                        d.ambiente.replace(',','.'));}
                    catch(Exception e){tempHist=Double.NaN;}
                    Historico.registrar(this,tempHist,d.ligado,lq); // item 22
                    arAlvo=d.alvo; arAmb=d.ambiente;
                    pintarFav(favAr,"❄  Ar",(d.ligado?"ON":"OFF")+" "+d.alvo+"°",d.ligado);
                    estado.setText(d.texto);
                    linhaQuarto.setText("Quarto "+d.ambiente+"° · ar "
                        +(d.ligado?"ON":"OFF")+" (alvo "+d.alvo+"°)");
                }
            });
        }).start();
    }

    private TextView texto(String t,int tam,int cor,boolean negrito){
        TextView v=new TextView(this);
        v.setText(t); v.setTextSize(tam); v.setTextColor(cor);
        if(negrito)v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0,6,0,6);
        return v;
    }
    private LinearLayout linha(){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(0,8,0,8);
        return l;
    }
    private Button botao(String t){
        Button btn=new Button(this);
        btn.setText(t); btn.setTextColor(Color.WHITE); btn.setTextSize(21);
        btn.setAllCaps(false); btn.setBackground(MainActivity.fundoBotao());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,84,1f);
        lp.setMargins(6,4,6,4); btn.setLayoutParams(lp);
        return btn;
    }
}
