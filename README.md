<p align="center">
  <img src="app/src/main/res/drawable-nodpi/lanparty_logo.webp" alt="LanParty" width="260">
</p>

<h1 align="center">LanParty</h1>

<p align="center">
  Áudio entre vários Androids, direto pela rede local.
  <br>
  Sem conta, sem nuvem e sem servidor externo.
</p>

<p align="center">
  <a href="https://github.com/KaykyFerro/LANParty-Audio/actions/workflows/android-build.yml">
    <img src="https://github.com/KaykyFerro/LANParty-Audio/actions/workflows/android-build.yml/badge.svg" alt="Android build">
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Network-LAN%20only-2563EB" alt="LAN only">
  <img src="https://img.shields.io/badge/Version-0.6.2-8B5CF6" alt="Version 0.6.2">
</p>

> **Status: protótipo experimental.** A versão 0.6.2 reduz a latência do fluxo ao vivo com blocos PCM de 10 ms, filas curtas por receptor e reprodução de baixa latência quando suportada pelo Android. A versão também mantém identificação dos aparelhos, volume individual e timeouts na conexão. Sincronização multiroom e reconexão automática continuam pendentes.

## Visão geral

O **LanParty** é um aplicativo Android experimental para enviar áudio de um aparelho anfitrião a outros celulares ou tablets conectados à mesma rede local.

O anfitrião pode iniciar uma Party usando a captura de reprodução do Android ou selecionar um arquivo de áudio. Os outros aparelhos podem procurar Parties anunciadas na rede e tentar entrar nelas.

O tráfego de descoberta e de áudio acontece dentro da LAN. O aplicativo não usa uma conta, backend hospedado ou serviço externo para transportar o áudio.

## O que existe hoje

| Recurso | Estado | Observação |
|---|---|---|
| Aplicativo Android | Implementado | Kotlin, Android SDK e interface nativa |
| Nome e identidade visual | Implementado | Nome exibido: LanParty |
| Exibição e cópia do IP local | Implementado | Mostra IPv4 e porta TCP |
| Criar Party com captura ao vivo | Implementado experimentalmente | Playback interno no Android 10+; não usa microfone |
| Selecionar arquivo local | Implementado experimentalmente | Decodificação inicial com MediaExtractor/MediaCodec |
| Anúncio de Party na LAN | Implementado | UDP broadcast |
| Encontrar Parties na rede | Implementado | Busca por janela de cinco segundos |
| Entrada manual por IP | Implementado | Aceita IP ou IP:porta |
| Recepção de áudio | Implementado experimentalmente | TCP e AudioTrack |
| Testes automatizados | Básicos | Cobrem o enquadramento do protocolo |
| Sincronização precisa entre aparelhos | Pendente | Não há relógio compartilhado nem correção de drift |
| Reconexão automática | Pendente | Uma queda encerra a conexão atual |
| Controle remoto de reprodução | Pendente | Play, pause, avançar e voltar não estão implementados |
| Lista de aparelhos conectados | Implementado | Anfitrião vê nome e IP dos receptores |
| Volume individual por participante | Implementado | Slider remoto por aparelho, sem afetar os demais |
| Remover participante | Implementado | Anfitrião encerra uma conexão individual |
| Reprodução em segundo plano no receptor | Pendente | O cliente ainda não usa serviço próprio em primeiro plano |
| Testes em aparelhos físicos | Pendente | A compilação não substitui testes de rede e áudio reais |

## Como usar

### 1. Preparar a rede

- Conecte o anfitrião e os receptores à mesma rede Wi-Fi.
- Evite redes de convidados.
- Verifique se o roteador não está usando **AP Isolation**, **Client Isolation** ou isolamento entre clientes.
- Para a descoberta automática, os aparelhos precisam estar no mesmo domínio de broadcast IPv4.

### 2. Criar uma Party

No aparelho anfitrião:

1. Abra o LanParty.
2. Confira o endereço IP e a porta exibidos na tela.
3. Toque em **Criar Party • Transmitir meu áudio**.
4. Conceda a permissão de áudio solicitada pelo Android.
5. Confirme a autorização de captura apresentada pelo sistema.
6. Aguarde o status **Party ativa** e reproduza áudio em um aplicativo compatível com a captura de reprodução do Android.
9. Os aparelhos conectados aparecem no painel do anfitrião com nome, IP, volume individual e opção de remoção.

Também existe a opção **Transmitir arquivo local**, que abre o seletor de arquivos do aparelho.

### 3. Encontrar e entrar em uma Party

Nos outros aparelhos:

1. Abra o LanParty.
2. Toque em **Encontrar Party na rede**.
3. Aguarde a busca terminar.
4. Escolha a Party encontrada e toque em **Entrar**.
5. Aguarde o status **Conectado ao anfitrião**. O anfitrião verá o nome e IP deste aparelho na lista de participantes.

A entrada manual continua disponível. Informe o IP do anfitrião ou cole o endereço completo no formato `192.168.1.10:39741`.

## Requisitos e compatibilidade

| Item | Requisito |
|---|---|
| Plataforma | Android |
| Versão mínima do aplicativo | Android 8.0 (API 26) |
| Captura de áudio de outros apps | Android 10 (API 29) ou superior |
| Build | JDK 17, Gradle 8.9 e Android SDK 35 |
| Rede | Wi-Fi/LAN IPv4 com comunicação entre clientes |
| Internet | Não é necessária durante o uso na LAN |

A captura ao vivo usa a API **Audio Playback Capture** e transmite o áudio reproduzido no aparelho anfitrião, não o microfone. O Android exige a permissão `RECORD_AUDIO` para liberar essa API, mas o código não seleciona uma fonte de microfone.

Um aplicativo de origem pode impedir a captura. Conteúdo protegido, DRM, chamadas e outros usos privados não são garantidos e podem não ser disponibilizados para o LanParty. A autorização do sistema é obrigatória; o aplicativo não tenta contorná-la.

## Rede e portas

| Porta | Protocolo | Finalidade |
|---|---|---|
| `39742` | UDP broadcast | Anúncio e descoberta de Parties |
| `39741` | TCP | Transporte do fluxo de áudio |

O anúncio UDP usa uma mensagem simples no formato:

```text
LANPARTY|1|<nome-da-party>|<porta-de-audio>
```

A conexão TCP começa com um cabeçalho de protocolo e continua com blocos de áudio PCM. A descoberta automática pode falhar em redes que bloqueiam broadcast, mesmo quando uma conexão TCP por IP ainda seria possível.

### Quando nenhuma Party aparece

- Confirme que os aparelhos estão no mesmo Wi-Fi e na mesma sub-rede.
- Desative temporariamente VPNs durante o teste.
- Verifique o isolamento de clientes no roteador.
- Permita tráfego UDP na porta 39742 e TCP na porta 39741 na rede local.
- Tente a entrada manual pelo IP mostrado no aparelho anfitrião.

## Compilar o projeto

### Ferramentas necessárias

- JDK 17
- Gradle 8.9
- Android SDK Platform 35
- Android SDK Build-Tools 35.0.0

O repositório ainda não inclui o Gradle Wrapper. Por isso, os comandos abaixo usam uma instalação local do Gradle 8.9.

### Executar testes e compilar

Na raiz do repositório:

```bash
gradle --version
gradle testDebugUnitTest assembleDebug
```

O APK de depuração será gerado em:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Para abrir no Android Studio, importe a pasta raiz como projeto Gradle e configure o JDK 17 e o Gradle 8.9.

### GitHub Actions

O workflow [Android APK](.github/workflows/android-build.yml) é executado em pushes para `main`, pull requests e execução manual. Ele:

1. Configura JDK 17, Gradle 8.9 e Android SDK 35.
2. Executa os testes unitários.
3. Compila o APK de depuração.
4. Publica o APK e os resultados de teste como artefatos da execução.

Os artefatos ficam disponíveis na página [Actions](https://github.com/KaykyFerro/LANParty-Audio/actions). O APK gerado pelo workflow é um build **debug**, não uma versão assinada para distribuição na Play Store.

## Arquitetura do projeto

Detalhes adicionais: [arquitetura técnica](docs/ARQUITETURA.md) e [plano de testes em aparelhos reais](docs/PLANO-DE-TESTES.md).

```text
LanParty/
├── .github/
│   └── workflows/
│       └── android-build.yml
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/kaykyferro/lanpartyaudio/
│   │   │   │   ├── MainActivity.kt
│   │   │   │   ├── audio/
│   │   │   │   │   └── AudioPlaybackService.kt
│   │   │   │   └── party/
│   │   │   │       ├── LivePartyHost.kt
│   │   │   │       ├── PartyClient.kt
│   │   │   │       ├── PartyDiscovery.kt
│   │   │   │       ├── PartyHost.kt
│   │   │   │       └── PartyProtocol.kt
│   │   │   ├── res/
│   │   │   └── AndroidManifest.xml
│   │   └── test/
│   └── build.gradle.kts
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── README.md
```

### Componentes

- **MainActivity:** interface, permissões, criação de Party, busca e entrada manual.
- **AudioPlaybackService:** serviço em primeiro plano para manter a sessão de captura ao vivo do anfitrião.
- **LivePartyHost:** captura áudio permitido pelo Android e distribui os blocos aos receptores conectados.
- **PartyHost:** caminho experimental de transmissão de arquivo local.
- **PartyAdvertiser / PartyBrowser:** anúncio e descoberta por UDP broadcast.
- **PartyClient:** conexão TCP e reprodução com AudioTrack.
- **PartyProtocol:** cabeçalho LPA2, frames PCM e comandos bidirecionais de controle.
- **PartySession:** estado dos participantes e encaminhamento dos comandos do anfitrião.

## Limitações conhecidas

Estas limitações são importantes para não confundir uma compilação bem-sucedida com um sistema já validado:

1. **Sincronização:** os aparelhos não compartilham relógio de reprodução. Variações de rede, buffers e início da conexão podem gerar diferenças audíveis.
2. **Reconexão:** se um receptor perde a conexão, o cliente atual não tenta entrar novamente automaticamente.
3. **Segundo plano:** o anfitrião da captura ao vivo usa serviço em primeiro plano. O receptor ainda depende da atividade/processo do aplicativo e pode ser interrompido pelo Android. O caminho de arquivo também ainda não tem um serviço de sessão dedicado.
4. **Baixa latência:** a captura ao vivo envia blocos PCM de aproximadamente 10 ms, mantém no máximo oito blocos pendentes por receptor e descarta áudio antigo quando um cliente atrasa. O receptor solicita o modo `LOW_LATENCY` do Android e usa um buffer menor. O sistema pode ignorar o modo e Wi-Fi instável ainda pode causar cortes.
5. **Controles:** o anfitrião já consegue ver, remover e ajustar o volume individual dos participantes. Controles remotos de play/pause/seek ainda não existem.
6. **Arquivo local:** o caminho inicial usa MediaCodec e um formato de transporte fixo. Diferentes taxas de amostragem e canais precisam de normalização/resampling antes de ser considerado robusto.
7. **Segurança:** o protocolo atual não oferece autenticação nem criptografia. Use apenas em uma rede confiável e não encaminhe as portas para a internet.
8. **Descoberta:** UDP broadcast pode ser bloqueado por roteadores, firewalls, VPNs e redes de convidados.
9. **Validação:** ainda são necessários testes em diferentes fabricantes, versões do Android, roteadores e quantidades de receptores.

## Roadmap

- [ ] Sincronização por timestamps e correção de drift entre receptores.
- [ ] Buffer adaptativo e estratégia de recuperação para conexões instáveis.
- [ ] Reconexão automática após perda temporária da LAN.
- [ ] Serviço em primeiro plano para reprodução nos receptores.
- [ ] Controles de reprodução exclusivos do anfitrião (play/pause/seek).
- [x] Volume individual, lista de participantes e remoção de dispositivos.
- [ ] Normalização de áudio para taxa de amostragem e canais compatíveis.
- [ ] Autenticação de participantes e opção de proteger uma Party.
- [ ] Testes instrumentados em aparelhos físicos.
- [ ] Gradle Wrapper e assinatura de release.

## Privacidade e segurança

- Não há backend ou conta remota no fluxo atual.
- A descoberta anuncia o nome da Party e a porta de áudio na rede local.
- O áudio segue pela LAN, sem criptografia nesta versão.
- A captura depende de autorização visível do Android e das regras do aplicativo de origem.
- Não use em Wi-Fi público ou redes que você não controla.
- Não exponha as portas do aplicativo à internet.

## Contribuição

Issues e pull requests são bem-vindos. Ao reportar problemas, inclua:

- Modelo do aparelho e versão do Android.
- Tipo de rede e modelo do roteador, quando relevante.
- Se o problema ocorre na descoberta, conexão ou reprodução.
- Logs relevantes do Logcat, removendo dados pessoais e endereços públicos.

## Licença

Ainda não há um arquivo de licença neste repositório. Até que uma licença seja adicionada, não presuma permissão para redistribuir ou incorporar este código em outros projetos.
