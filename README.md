# LanParty

Aplicativo Android experimental para reproduzir áudio de um aparelho em outros celulares/tablets da mesma rede local.

## Transmitir o áudio que está tocando no aparelho
1. Conecte todos os aparelhos à mesma rede Wi-Fi.
2. Abra o LanParty. O IP e a porta TCP **39741** aparecem na tela principal.
3. Toque em **CRIAR PARTY • TRANSMITIR MEU ÁUDIO**.
4. Confirme a captura no diálogo de autorização do Android.
5. Comece a reproduzir música em outro aplicativo que permita captura.
6. Nos receptores, informe o IP do anfitrião e toque em **ENTRAR NA PARTY**.

O botão **COPIAR MEU IP** copia o endereço IP e a porta para compartilhar com os participantes.

## Transmitir um arquivo local
O botão **TRANSMITIR ARQUIVO LOCAL** abre o seletor de arquivos e mantém o modo de transmissão de arquivos como alternativa separada.

## Requisitos e limitações da captura ao vivo
- Captura de reprodução de outros apps exige Android 10 (API 29) ou superior.
- O Android sempre exibe um pedido de autorização de captura. O app não tenta contornar essa permissão.
- O aplicativo de origem precisa permitir captura de reprodução. Apps que bloqueiam captura, chamadas privadas ou conteúdo protegido/DRM podem não transmitir.
- O áudio capturado é enviado como PCM estéreo 48 kHz/16-bit pela porta TCP 39741.
- Todos os aparelhos precisam estar na mesma LAN; redes de convidados ou roteadores com isolamento de clientes podem bloquear a conexão.
- Perda de Wi-Fi, economia agressiva de bateria, encerramento forçado ou desligamento ainda podem interromper uma sessão.
- Esta versão não captura vídeo nem transmite tela.

## Compilar
Requer Android SDK API 35, JDK 17 e Gradle 8.9:
```bash
gradle assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.

O GitHub Actions compila o APK de debug em cada push e publica o arquivo como artefato da execução.
