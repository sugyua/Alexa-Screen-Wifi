# Alexa Screen Wi-Fi 📺

Usar a **Echo Show 8 (2ª geração, Android, 1280x800, sem Play Store)**
como tela do PC Windows pelo Wi-Fi.

## ⚠️ Leia primeiro: espelho × monitor novo

- **Monitor estendido de verdade** (janela arrastada pra Echo, Windows
  enxergando 4 monitores): quem faz é o **spacedesk** — driver pronto
  no PC + viewer HTML5 no navegador da Echo (sem Play Store).
  Passo a passo em [docs/DECISAO.md](docs/DECISAO.md). ⭐ Comece por ele.
- **Este app** espelha um monitor ou recorte existente em tela cheia,
  com toque virando clique no PC. Não cria monitor novo (isso exige
  driver de display virtual assinado — decisão documentada no mesmo
  arquivo). Ótimo para deixar o Sensor Panel ou um recorte fixo na Echo.

## Arquitetura

```
PC Windows                                Echo Show 8
┌─────────────────────────┐   Wi-Fi      ┌──────────────────────┐
│ emissor/emissor.py      │  MJPEG       │ app Android (APK)    │
│ captura monitor/recorte ├─────────────►│ tela cheia 1280x800  │
│ (mss + Pillow)          │  :8791       │ reconecta sozinho    │
│                         │◄─────────────┤ toque = clique       │
└─────────────────────────┘  POST /clique└──────────────────────┘
```

## Testar em 2 minutos

### 1. Emissor no PC

Dois cliques em **`emissor/iniciar-emissor.cmd`** (instala `mss` +
`Pillow` na primeira vez). A janela mostra o endereço, ex.:
`192.168.0.10:8791`. Deixe aberta. Firewall perguntou? Permitir na
rede privada.

Opções: `python emissor.py --monitor 2` (outro monitor),
`--recorte 0,0,1280,800` (só um pedaço), `--fps 20`,
`--qualidade 80`, `--teste` (frames sintéticos, sem capturar).

### 2. App na Echo (sem Play Store)

1. Baixe o APK: aba **Actions** deste repo → build mais recente →
   artefato **alexa-screen-apk** (ou compile: `gradle :app:assembleDebug`).
2. Passe o `app-debug.apk` para a Echo (navegador dela baixando do
   GitHub, cabo USB ou compartilhamento na rede).
3. Abra o arquivo e permita **instalar apps de fontes desconhecidas**
   para o gerenciador de arquivos/navegador, se o Android pedir.
4. Abra o **Alexa Screen**, digite o endereço do emissor
   (`192.168.0.10:8791`) e toque em **CONECTAR**. Fica salvo.
   Toque longo na tela troca o endereço.

Sem instalar nada: abra `http://IP-DO-PC:8791/` no navegador da Echo —
mostra o mesmo stream (sem o toque-clique do app).

## Som e Spotify

- Bluetooth: a Echo já foi caixa de som do PC antes do Android;
  confirmar se continua pareada é teste no aparelho
  (Configurações > Bluetooth nela, parear no Windows).
- spacedesk também redireciona o áudio do PC para a Echo.
- Spotify sem Play Store: **open.spotify.com** no navegador dela ou
  Spotify Connect controlando pelo celular/PC.

## Limites honestos

- Latência de Wi-Fi: painel/chat/vídeo ok; jogo rápido, não.
- MJPEG gasta banda (teste sintético: ~2,3 Mbps a 15 fps/1280x800;
  tela real tende a mais). Wi-Fi 5 GHz ajuda.
- Toque = clique simples. Arrastar, botão direito e teclado: futuro.
- PC desligado = sem stream (a Echo volta sozinha ao painel/Ultron
  dos outros itens; o app fica tentando reconectar).

## Estrutura

| Pasta | O que é |
|---|---|
| `app/` | app Android (Java, sem dependências, minSdk 24) |
| `emissor/` | emissor Python p/ Windows (+ `.cmd` de iniciar) |
| `docs/DECISAO.md` | spacedesk × app próprio, números e porquês |
| `.github/workflows/` | build do APK (1 artefato pequeno, 7 dias) |
