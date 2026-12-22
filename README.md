# Lala — Mouse to Touch

Aplicativo Android experimental que lê o movimento relativo de um mouse físico e o converte em um gesto de toque contínuo. Foi pensado para testar movimento de câmera em jogos Android, incluindo Roblox.

## Estado real do projeto

⚠️ **Experimental. Ainda não há garantia de funcionamento em todos os aparelhos ou jogos.** A captura de eventos depende de o Shizuku conseguir executar `getevent` e ler o dispositivo de entrada do mouse. A injeção usa `AccessibilityService.dispatchGesture()`, uma API de acessibilidade que pode ter latência e não equivale a entrada nativa de mouse.

## Como funciona

1. O Shizuku executa `getevent -lp` para procurar automaticamente um dispositivo com movimento relativo X/Y e botões esquerdo/direito.
2. O app lê os eventos `REL_X`, `REL_Y` e `BTN_RIGHT` do dispositivo escolhido.
3. Enquanto o botão direito estiver pressionado, o Lala envia um gesto de toque contínuo. Ao soltar o botão direito, encerra o gesto.
4. O botão esquerdo continua sendo tratado normalmente pelo Android e pelo jogo; o Lala não injeta um toque extra no centro da tela.

O antigo quadrado vermelho foi removido. Ele era apenas decorativo e não participava do controle.

## Compilar

O workflow em `.github/workflows/build.yml` compila automaticamente ao enviar alterações para a branch `main`, ou manualmente pela aba Actions.

Quando terminar:
1. Abra a execução **Build APK** na aba Actions.
2. Baixe o artifact `mouse-to-touch-debug-apk`.
3. Extraia o ZIP e instale `app-debug.apk`.

## Configurar no Android

1. Instale e inicie o Shizuku usando Depuração sem fio.
2. Abra o Lala e toque em **Conceder permissão Shizuku**.
3. Ative o serviço **Mouse to Touch** nas configurações de Acessibilidade.
4. Deixe o campo de dispositivo vazio para detecção automática. Só informe `/dev/input/eventX` manualmente se a detecção automática falhar e você souber o caminho correto.
5. Toque em **Iniciar captura**.
6. Confira a notificação do Lala. Ela informa se encontrou o mouse ou se houve falha.
7. No jogo, segure o botão direito para iniciar o movimento da câmera e solte para encerrar.

## Limitações conhecidas

- Se o sistema não permitir que o Shizuku leia o dispositivo `/dev/input/eventX`, a captura falhará.
- A lista de dispositivos pode conter touchpads e outros dispositivos. A detecção procura movimento relativo X/Y e botões esquerdo/direito, mas alguns fabricantes expõem os dispositivos de forma diferente.
- `dispatchGesture()` foi criada para acessibilidade e automação, não para jogos em tempo real. Pode haver atraso, interrupção ou incompatibilidade com determinados jogos.
- O toque sintético pode não ser interpretado pelo Roblox exatamente como um movimento de mouse com botão direito. Este comportamento precisa ser testado no aparelho e no jogo.
- A mira visual/overlay não é necessária e foi removida.

## Segurança

O Lala pede permissões de Shizuku e Acessibilidade porque precisa ler eventos de entrada e enviar gestos. Conceda essas permissões apenas se confiar no código. O projeto é experimental e deve ser usado por sua conta e risco.
