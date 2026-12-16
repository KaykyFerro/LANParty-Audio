# LanParty

Aplicativo Android experimental para reproduzir áudio de um aparelho em outros celulares/tablets da mesma rede local.

## Encontrar uma Party na rede
1. Todos os aparelhos devem estar conectados à mesma rede Wi-Fi/LAN.
2. No anfitrião, inicie **Criar Party** ou **Transmitir arquivo local**.
3. Nos outros aparelhos, toque em **ENCONTRAR PARTY NA REDE**.
4. Escolha uma Party encontrada e toque em **ENTRAR**. A entrada manual por IP continua disponível.

A descoberta usa anúncios UDP broadcast na porta 39742. O áudio é transmitido por TCP na porta 39741. Não há servidor externo nem necessidade de internet.

Se nenhuma Party aparecer, verifique se os dispositivos estão na mesma sub-rede e se o roteador permite broadcast/comunicação entre clientes. Redes de convidados e opções como AP/client isolation podem bloquear a descoberta. Nesse caso, use o IP exibido pelo anfitrião.

## Transmitir áudio do aparelho
A captura de áudio de outros aplicativos exige Android 10 (API 29) ou superior, permissão RECORD_AUDIO e confirmação no diálogo de captura do Android. O aplicativo de origem precisa permitir captura; DRM ou políticas de bloqueio impedem a retransmissão.

## Transmitir arquivo local
Use **TRANSMITIR ARQUIVO LOCAL** para selecionar um arquivo de áudio no anfitrião.

## Compilar
Requer Android SDK API 35, JDK 17 e Gradle 8.9:
```bash
gradle assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.
