# Manual do usuário — GuiaSense

Este manual é para **quem usa o óculos** e para **quem ajuda a configurar** (familiar,
acompanhante, professor). Não precisa saber programar.

> **Versão ilustrada:** [Manual-GuiaSense.pdf](manual/Manual-GuiaSense.pdf), com desenhos das
> vibrações e prints do app (fonte em [manual/manual-ilustrado.html](manual/manual-ilustrado.html)).

## O que o GuiaSense faz

O óculos tem um sensor laser na frente que mede a distância até o que está à frente do
rosto: galhos, placas, portas, orelhões. Quando algo está perto, o **relógio vibra no pulso**:

| O que você sente no relógio | Significa |
|---|---|
| 1 vibração curta | Obstáculo ainda longe (perto do limite do alcance) |
| 2 vibrações, repetindo a cada 3 s | Obstáculo a meia distância |
| 3 vibrações longas, repetindo a cada 3 s | Obstáculo **muito perto** — pare |
| 4 vibrações curtas | O **sensor do óculos falhou**: o caminho NÃO está sendo verificado |
| 2 vibrações bem longas — aviso "Óculos desconectado" | O celular perdeu contato com o óculos: **você não está sendo avisado** de obstáculos |

O GuiaSense **complementa** a bengala: ela continua sendo usada para o chão.

## O que você precisa

- O óculos GuiaSense, carregado.
- Um celular Android com o app **Guia Sense** instalado.
- Um smartwatch pareado ao celular (Galaxy Watch, Wear OS ou outro que mostre as
  notificações do celular).
- Internet é **opcional**: sem ela, o alerta continua funcionando pelo Bluetooth
  (veja "Funciona sem internet?").

## Primeira configuração (com ajuda)

1. **Carregue o óculos** pelo conector USB-C.
2. **Instale o app** no celular e abra-o.
3. Toque em **"Iniciar alertas no relógio"** e aceite as permissões que o Android pedir:
   - **Notificações** — é por elas que o relógio vibra;
   - **Dispositivos próximos / Bluetooth** — é o que faz o alerta funcionar sem internet.
4. Siga o passo a passo **"Garantir alertas com a tela apagada"** que o app mostra
   (economia de bateria e modo Não perturbe). Sem isso o Android pode silenciar os alertas.
5. No celular, abra o app do relógio (ex.: **Galaxy Wearable**) → Notificações → ative o
   **Guia Sense** e a opção de mostrar mesmo usando o celular.
6. **Wi-Fi do óculos** (opcional, para o acompanhamento pela internet):
   1. Ligue o óculos. Sem rede salva (ou sem achar a rede salva por 3 minutos) ele cria a
      rede **GuiaSense-Setup** (a senha está
      na etiqueta do óculos ou com quem montou o dispositivo).
   2. Conecte o celular nessa rede e abra **http://192.168.4.1**.
   3. Escolha a rede de casa (2,4 GHz), digite a senha e toque em **Salvar e reiniciar**.

## Uso no dia a dia

1. Ligue o óculos e coloque-o no rosto.
2. No app, deixe os alertas ligados. A notificação fixa mostra a situação:
   - **"Conectado ao óculos por Bluetooth (funciona sem internet)"** — tudo certo;
   - **"Conectado ao óculos pela internet"** — funcionando, mas sem o Bluetooth;
   - **"Óculos offline"** — o celular não recebe nada do óculos (veja Problemas).
3. Caminhe normalmente. O relógio vibra conforme a tabela do início.

## Ajustar o alcance (distância máxima de aviso)

Pelo app ou pelo site **https://guiasense.github.io/GuiaSense/**:

- **Perto (1,00 m)** — ambientes fechados, corredores, casa.
- **Médio (1,50 m)** — ruas e lugares abertos.
- **Ajuste fino** — de 0,50 m a 2,00 m, pelo controle deslizante.

As faixas acompanham o alcance: com 1,00 m, vibração forte abaixo de 0,40 m, média entre
0,40 e 0,70 m, leve entre 0,70 e 1,00 m.

O app manda o novo alcance direto para o óculos por **Bluetooth**, sem precisar de internet
(o site usa a internet). O óculos **guarda na memória**: continua usando o último valor
depois de desligado.

Com o **TalkBack**, ajuste o controle deslizante e espere: o app salva sozinho e avisa.

## Funciona sem internet?

**Sim.** O óculos mede e decide o alerta sozinho, e manda o alerta direto para o celular
por **Bluetooth**. O celular gera a notificação e o relógio vibra. Sem internet:

- ✅ os alertas de obstáculo continuam;
- ✅ o alcance usado é o último cadastrado;
- ✅ a tela do app mostra a distância e o alerta ao vivo;
- ✅ dá para **mudar** o alcance pelo app, com o celular perto do óculos;
- ❌ o site não mostra o óculos ao vivo.

Quando a internet volta, o óculos envia o estado atual ao banco sozinho.

Para o Bluetooth funcionar o **celular precisa estar perto** (no bolso, na bolsa) e com o
Bluetooth ligado.

## Problemas comuns

| Sintoma | O que fazer |
|---|---|
| Relógio não vibra, mas o celular mostra o alerta | Verifique as notificações do Guia Sense no app do relógio (passo 5) |
| Nada vibra e o app diz "Óculos offline" | Óculos ligado e carregado? Bluetooth do celular ligado? Aproxime o celular do óculos |
| Alerta "Falha no sensor do óculos" | Não confie no caminho livre. Desligue e ligue o óculos; se persistir, procure quem fez a manutenção |
| Os alertas param com a tela apagada | Refaça "Garantir alertas com a tela apagada" no app |
| A rede GuiaSense-Setup não aparece | O óculos já está conectado a uma rede salva (ela só aparece depois de 3 minutos sem achar essa rede). Para trocar de rede, peça ajuda técnica |
| O alcance mudou no app mas o óculos não obedece | Aproxime o celular, com o Bluetooth ligado, e ajuste de novo |

## Cuidados

- O sensor laser não enxerga bem vidro, superfícies muito escuras e luz do sol forte.
- O sensor só "vê" o que está à frente do rosto, num cone estreito.
- Carregue o óculos e o relógio todos os dias.
- Em caso de dúvida, **pare** e use a bengala.
