# App para iPhone

App em Swift, na pasta [`GuiaSense.iOS`](../GuiaSense.iOS). Requer iOS 16 ou mais novo.

**O que faz:** mostra distância e alerta ao vivo, muda o alcance, gera as notificações que o
relógio repete e funciona com o VoiceOver. Usa **só o Bluetooth**: não lê o Firebase, então o
iPhone precisa estar perto do óculos. Quando o óculos tem Wi-Fi, ele mesmo leva o novo
alcance ao banco.

## Compilar sem Mac

O GitHub compila e testa a cada envio para a branch `ios` ou `main`
([ios.yml](../.github/workflows/ios.yml)). Para baixar o app:

1. Entre no GitHub e abra **Actions > App iOS**.
2. Abra a execução mais recente com ✔ e, em **Artifacts**, baixe **GuiaSense-iPhone**.
3. Extraia o `.zip`: dentro está o `GuiaSense.ipa`.

## Instalar pelo Windows

O `.ipa` sai sem assinatura. Uma ferramenta como o [Sideloadly](https://sideloadly.io)
assina com a sua conta Apple e instala por cabo. Ela não é da Apple e pede o login da conta:
se preferir, use uma conta Apple criada só para isso.

1. Conecte o iPhone por cabo e toque em **Confiar**.
2. No Sideloadly, escolha o `GuiaSense.ipa` e a conta Apple, e inicie.
3. No iPhone, em **Ajustes > Geral > VPN e Gerenciamento de Dispositivo**, confie na conta.
4. Ative **Ajustes > Privacidade e Segurança > Modo de Desenvolvedor** e reinicie.

Com a conta gratuita, o app para de abrir depois de **7 dias**: instale de novo.

## Usar

1. Ligue o óculos e abra o app. Permita o **Bluetooth**.
2. Toque em **Iniciar alertas** e permita as **notificações**.
3. Pode apagar a tela ou usar outros apps, mas **não feche o Guia Sense arrastando para
   cima**: os alertas param. Nesse caso, o iPhone avisa "Alertas parados" em até 8 segundos.

## Limites do iOS

- A vibração 1, 2 ou 3 vezes conforme o nível só acontece com o app aberto. Em segundo plano,
  a vibração é a padrão das notificações.
- Os modos Foco e Não Perturbe podem silenciar os alertas: libere o Guia Sense neles.
- O simulador não tem Bluetooth: teste com o iPhone e o óculos de verdade.

## Roteiro de teste no iPhone

| # | Passo | Esperado |
|---|---|---|
| 1 | Abrir o app com o óculos ligado | "Óculos conectado por Bluetooth" |
| 2 | Aproximar a mão do sensor com os alertas ligados | Notificação e vibração |
| 3 | Repetir com a tela apagada por 10 minutos | Os alertas continuam |
| 4 | Mudar o alcance, fechar e abrir o app | O novo valor aparece |
| 5 | Desligar o óculos | "Alertas parados" em até 8 s |
| 6 | Religar o óculos | Reconecta sozinho |
| 7 | Desligar e religar o Bluetooth do iPhone | Reconecta sozinho |
| 8 | Fechar o app arrastando para cima | "Alertas parados" em até 8 s |
