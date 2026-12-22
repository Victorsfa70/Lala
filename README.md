# Lala Mouse Fix — experimental

Aplicativo Android experimental para transformar movimentos relativos de um mouse físico em um gesto de arraste por toque. O foco é testar movimento de câmera no Roblox Android e no Samsung DeX, sem root, Magisk, KernelSU, LSPosed ou alteração do Knox.

## O que esta versão faz

- Lê eventos `REL_X`, `REL_Y` e `BTN_RIGHT` por `getevent` executado com a identidade shell do Shizuku.
- Detecta automaticamente um dispositivo que anuncia os eixos e botões esperados; também permite informar `/dev/input/eventX`.
- Enquanto o botão direito está pressionado, converte deltas relativos em um gesto de arraste de acessibilidade.
- Encadeia os gestos usando `StrokeDescription.continueStroke()` e espera `onCompleted` antes de enviar a próxima continuação.
- Trata `onCancelled` e recusas de `dispatchGesture()`, em vez de continuar enviando gestos sem saber se foram aceitos.
- Seleciona automaticamente uma tela externa quando possível e permite escolher manualmente um display.
- Atualiza o alvo quando o DeX adiciona/remove uma tela, sem trocar o display no meio de um arraste ativo.
- Começa o arraste na metade direita da tela, onde jogos mobile normalmente recebem o movimento da câmera.
- Permite ajustar a sensibilidade e parar a captura pela tela do aplicativo ou pela notificação.
- Não cria a mira/quadrado vermelho antigo.

## Limitação essencial: não é Pointer Capture nativo

O Lala **não injeta código no processo do Roblox e não chama `requestPointerCapture()` na janela do Roblox**.

O leitor `getevent` é passivo: ele observa eventos do dispositivo, mas não executa `EVIOCGRAB`. Portanto, o Android continua entregando o mouse físico normalmente aos aplicativos. O clique esquerdo permanece nativo; o botão direito é observado pelo Lala para iniciar o arraste sintético, mas também pode continuar chegando ao jogo como evento físico.

A alternativa usa `AccessibilityService.dispatchGesture()` para enviar toques. Alguns jogos podem ignorar, cancelar ou interpretar esses gestos de maneira diferente de um mouse relativo real. A latência e o resultado no Roblox/DeX precisam ser medidos no aparelho. O projeto não promete ocultar o cursor físico nem reproduzir integralmente o comportamento do módulo root PointerCapture Fix.

## Requisitos

- Android 8.0 ou superior.
- Shizuku iniciado (no Note10+ com Android 12, pode ser iniciado por Depuração sem fio).
- Permissão Shizuku concedida ao Lala.
- Serviço de Acessibilidade do Lala ativado.
- Mouse físico que anuncie `REL_X`, `REL_Y`, `BTN_LEFT` e `BTN_RIGHT`.

O Shizuku pode precisar ser iniciado novamente após reinicializar o telefone quando estiver usando Depuração sem fio.

## Como usar

1. Inicie o Shizuku pela Depuração sem fio.
2. Abra o Lala e conceda a permissão Shizuku.
3. Ative **Mouse to Touch** nas configurações de Acessibilidade.
4. Em **Tela onde o Roblox está aberto**, escolha Automático ou selecione o display do DeX.
5. Deixe o caminho do dispositivo vazio para detecção automática. Só informe um caminho manual se souber qual é o evento do mouse.
6. Ajuste a sensibilidade.
7. Toque em **Iniciar captura**.
8. Abra o Roblox na tela selecionada e segure o botão direito para movimentar a câmera.
9. Solte o botão direito para encerrar o arraste. Para encerrar tudo, use **Parar captura** ou a ação **Parar** da notificação.

## Build

A workflow **Build Lala Mouse Fix APK** é acionada ao enviar commits para `main` ou `fix/no-root-relative-mouse-v020`, e também pode ser executada manualmente.

O artefato produzido chama-se `lala-mouse-fix-debug-apk` e contém `app-debug.apk`.

## Segurança

Não requer root nem bootloader desbloqueado. Não exige firmware modificado e não deve disparar o Knox Warranty Bit. A permissão de Acessibilidade é poderosa: conceda-a somente após revisar e confiar no código. O app usa Shizuku para executar `getevent` com identidade shell.
