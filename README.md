# LANParty Audio

Aplicativo Android para tocar a mesma fonte de áudio em vários celulares/tablets pela rede local (LAN), sem depender de serviços externos.

## Estado atual
Primeira base de desenvolvimento. O modo de arquivos locais será implementado primeiro; a captura de áudio de outros apps depende das restrições da API Android e de cada app de origem.

## Requisitos
- Android 8.0 (API 26) ou superior.
- Dispositivos na mesma rede Wi-Fi, com comunicação entre clientes permitida pelo roteador.
- Android Studio recente e JDK 17.

## Compilar
Abra o projeto no Android Studio ou execute:
```bash
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.

O GitHub Actions compila o APK de debug em cada push e publica o arquivo como artefato da execução.

## Uso previsto
1. O anfitrião escolhe **Criar Party**.
2. Seleciona um arquivo de áudio.
3. Os receptores entram informando o endereço IP e a porta exibidos pelo anfitrião.
4. Somente o anfitrião controla play/pause/stop e a seleção da faixa.

## Arquitetura
- TCP para controle e transporte confiável inicial.
- Áudio PCM 48 kHz, 16-bit, estéreo no transporte.
- Buffer no receptor para absorver variações da rede.
- Serviço em primeiro plano no receptor para tocar com a tela apagada.
- Descoberta automática UDP e controles finos por dispositivo serão incrementados nas próximas versões.

## Limitações importantes
- Não existe garantia de conexão permanente se um aparelho perder Wi-Fi, ficar sem bateria, for encerrado pelo sistema ou se o roteador bloquear comunicação entre clientes. O cliente deve tentar reconectar.
- A captura de áudio de outros aplicativos exige API compatível, autorização quando aplicável e que o aplicativo de origem permita captura. Apps com DRM ou bloqueio de captura não podem ser retransmitidos.
- Nesta primeira base, a fonte implementada é arquivo local selecionado pelo anfitrião. A captura de outros apps ainda não está concluída.
- O volume físico do receptor continua sob controle do usuário e do Android; controle remoto de ganho individual será adicionado depois.

## Privacidade
Use somente em redes locais confiáveis. Não exponha a porta de transmissão à internet. Transmita apenas áudio que você tenha direito de reproduzir e compartilhar.

## Licença
A definir.
