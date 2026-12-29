# Decisão: monitor de verdade × app nosso (29/12/2026)

Pergunta: como a Echo Show 8 (Android, sem Play Store, 1280x800) vira a
**4ª tela** do PC Windows que já tem 3 monitores?

## Os dois caminhos

### A) spacedesk — monitor estendido DE VERDADE ⭐ caminho principal

- Driver pronto e assinado no PC cria um **monitor virtual novo** no
  Windows: arrasta janela pra Echo igual aos outros 3 monitores.
- Viewer Android oficial existe, mas é distribuído pelas lojas
  (Play/Amazon/etc.) — e a Echo **não tem Play Store**.
- Saída sem loja: o **viewer HTML5** roda no navegador da Echo
  (beta; Firefox não é suportado — usar o navegador padrão/Chromium).
  Driver no PC: download oficial em https://www.spacedesk.net
- Grátis para uso pessoal. Latência depende do Wi-Fi; USB tende a ser
  melhor, se a ROM aceitar o modo acessório.
- Também pode levar **áudio** do PC para a Echo pelo próprio spacedesk.

### B) App nosso (este repo) — espelho/recorte, NÃO monitor novo

- Emissor Python captura um monitor/janela/recorte e manda MJPEG
  pelo Wi-Fi; app Android nosso mostra em tela cheia e devolve o
  toque como clique.
- **Não cria monitor no Windows.** Sem driver de display virtual,
  nenhum app cria: o Windows só enxerga os 3 monitores físicos.
- Criar driver próprio (IddCx/UMDF) exige assinatura: driver sem
  assinatura só carrega com *test signing* ligado (bcdedit + reboot,
  marca d'água na área de trabalho, enfraquece a segurança e pode
  conflitar com anti-cheat/jogos). Assinatura de produção passa pelo
  processo da Microsoft (conta de desenvolvedor de hardware, custo e
  burocracia). **Não vale** para uso pessoal tendo o spacedesk pronto.
- Onde o app nosso ganha: zero driver, funciona mesmo se o spacedesk
  não rodar nessa ROM, ideal para deixar o **Sensor Panel / um recorte
  fixo** morando na Echo, com toque clicando no PC.

## Recomendação

1. **Quarta tela de verdade:** spacedesk (driver no PC + viewer HTML5
   no navegador da Echo). Testar primeiro — é o que tu pediu.
2. **Plano B / tela fixa:** este app (APK nosso + emissor), para
   espelhar monitor ou recorte com toque, sem driver nenhum.

## Números medidos (não inventados)

Teste local do emissor em modo sintético (`--teste`, frames 1280x800
gerados, qualidade JPEG 70, alvo 15 fps), nesta máquina de build:

- 48 frames em 3,18 s = **15,1 fps** entregues
- ~19 KB/frame, ~**2,3 Mbps** no stream
- Tela real do Windows comprime pior (texto/foto): esperar frame
  maior e banda maior no PC de verdade — só o teste lá prova.
- Latência Wi-Fi não medida aqui: MJPEG costuma ficar na casa de
  dezenas a poucas centenas de ms em rede local boa; jogo rápido
  não é o uso — painel, chat, vídeo e janelas paradas são.

## Som / Spotify

- A Echo já foi caixa de som Bluetooth do PC antes do Android
  ("Echo Show 8-3XE"). Se o pareamento sobreviveu à troca de sistema
  é teste no aparelho: Configurações > Bluetooth nela + parear no PC.
- spacedesk também pode redirecionar o áudio do PC para a Echo.
- Spotify sem Play Store: **Spotify Connect** (controlar pelo celular/
  PC e tocar nela, se o app/web player estiver aberto) ou
  **open.spotify.com** no navegador dela. Sem conta nova.

## Wake word "Ultron" (item 2, 29/12/2026)

Opções avaliadas: openWakeWord (modelo custom exige treino; prontos são
"hey jarvis" etc.), Porcupine (conta/chave — descartado), SpeechRecognizer
do Android (sem serviço de voz do Google na ROM, não é contínuo offline),
sherpa-onnx KWS (modelo 3,3M int8 ~5 MB, palavra custom por tokens, mas
integração nativa mais pesada/complexa) e **Vosk PT pequeno offline**
(escolhido: biblioteca Android no Maven, Java simples, sem conta).

Achado testado com voz sintetizada: "ultron" **não existe no vocabulário**
do modelo PT (nem do EN) — o Vosk ouve "o trono" / "o outro" / "outro" /
"ultra" no início da frase. O gatilho é esse padrão no começo da fala,
com sensibilidade configurável (estrita/normal/sensível) e cooldown.
Frase começando com "outro..." pode acordar na sensibilidade normal —
a estrita evita isso.

Modelo `vosk-model-small-pt-0.3.zip` (32 MB, fonte oficial
alphacephei.com, SHA-256
`6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7`)
baixa uma vez na primeira ativação e fica no aparelho; depois é 100%
offline e sem PC. APK só leva a biblioteca Vosk (arm64).
