# LanParty

Aplicativo Android para compartilhar áudio entre celulares e tablets na mesma rede local (LAN).

## Identidade visual
- Nome exibido: **LanParty**
- Logo neon roxa usada na tela principal e como ícone do aplicativo.
- Arquivo: `app/src/main/res/drawable-nodpi/lanparty_logo.webp`

## Compilar
Requer Android SDK (API 35), JDK 17 e Gradle 8.9:
```bash
gradle assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.

O GitHub Actions compila o APK de debug em cada push e publica o APK como artefato da execução.

## Escopo atual
O protótipo inicial seleciona um arquivo de áudio no anfitrião e abre uma porta TCP para receptores na mesma LAN. Descoberta automática, sincronização precisa, reconexão, controle individual de volume e captura de áudio de outros apps ainda precisam de implementação e testes em aparelhos reais.

A captura de reprodução de outros aplicativos é limitada pelo Android, pela autorização do usuário e pela política de captura de cada app de origem. Conteúdo protegido/DRM não pode ser retransmitido.

Não exponha a porta do app à internet. Use somente conteúdo que você tenha direito de reproduzir e transmitir.
