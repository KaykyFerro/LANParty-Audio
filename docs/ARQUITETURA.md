# Arquitetura técnica

## Visão geral

O LanParty é um aplicativo Android sem backend. O anfitrião abre um servidor TCP na porta 39741 e anuncia a Party por UDP broadcast na porta 39742. Os participantes localizam a Party, conectam-se ao anfitrião e enviam uma identificação do aparelho pelo canal TCP.

O canal TCP é bidirecional: o anfitrião envia áudio e comandos de volume; o receptor envia o nome do aparelho ao entrar.

```mermaid
flowchart LR
    H[Android anfitrião]
    CAP[AudioPlaybackCapture / MediaProjection]
    FILE[MediaExtractor / MediaCodec]
    TCP[Servidor TCP :39741]
    UDP[Anúncio UDP :39742]
    FIND[PartyBrowser]
    CLIENT[PartyClient / AudioTrack]
    STATE[PartySession]
    UI[Painel do anfitrião]
    R[Android receptor]

    H --> CAP --> TCP
    H --> FILE --> TCP
    H --> UDP
    UDP --> FIND --> CLIENT
    TCP <--> CLIENT
    CLIENT --> R
    TCP --> STATE --> UI
    UI -->|volume / remover| TCP
```

## Descoberta

O anfitrião envia um datagrama UDP broadcast aproximadamente a cada 1,2 segundo:

```text
LANPARTY|1|<party-name>|<tcp-port>
```

O receptor abre um socket UDP na porta 39742 durante uma janela de busca (cinco segundos por padrão), valida os campos básicos e agrupa as respostas pelo endereço IPv4 de origem.

O mecanismo depende do domínio de broadcast local. Redes com isolamento de clientes ou filtros de broadcast podem impedir a descoberta.

## Transporte TCP LPA2

A porta TCP 39741 usa um protocolo bidirecional:

1. Cabeçalho binário com magic `LPA2`, taxa de amostragem, canais e profundidade de bits.
2. Frames PCM: inteiro positivo com tamanho do bloco, seguido pelos bytes PCM.
3. Frames de controle: marcador `-1`, seguido pelo código do comando e seus parâmetros.

Comandos atuais:

| Direção | Comando | Dados |
|---|---|---|
| Receptor → anfitrião | `CLIENT_HELLO` | Nome do aparelho via UTF |
| Anfitrião → receptor | `HOST_SET_VOLUME` | Volume entre 0 e 100 |

Os inteiros de enquadramento são big-endian por meio de DataOutputStream. O payload PCM é little-endian. O escritor do anfitrião serializa os frames em uma fila por receptor para impedir que os comandos de volume se misturem com os blocos PCM.

O cliente aplica o volume no AudioTrack remoto. O anfitrião também mantém o endereço IP, nome e volume atual de cada socket conectado. A ação de remover encerra apenas a conexão daquele participante.

O cabeçalho usa `LPA2`; os dois aparelhos precisam usar uma versão do aplicativo compatível com esse protocolo. Clientes de versões anteriores devem atualizar o APK.

## Conexão e timeouts

- A abertura TCP usa timeout de seis segundos.
- A leitura do cabeçalho LPA2 usa timeout de oito segundos.
- Depois da negociação bem-sucedida, o timeout de leitura é removido para permitir áudio contínuo.
- A interface recebe callback assim que o cabeçalho é validado e o AudioTrack é iniciado. O status não fica preso em "Conectando" enquanto a thread continua reproduzindo.
- Falhas de conexão antes da conclusão da negociação são devolvidas à interface com a mensagem de erro.

## Estado e interface do anfitrião

`PartySession` mantém o estado em processo entre a Activity e o serviço de captura em primeiro plano. A Activity observa a lista de participantes, exibe nome e IP e oferece controles individuais de volume e remoção.

Tanto a Party ao vivo quanto a Party de arquivo local publicam e controlam os participantes por meio do mesmo estado.

## Ciclo de vida

- A captura ao vivo roda em AudioPlaybackService como serviço em primeiro plano do tipo mediaProjection.
- O receptor atual roda em uma thread iniciada pela Activity e ainda não possui serviço de reprodução próprio.
- A transmissão de arquivo é iniciada pela Activity e ainda não tem serviço dedicado.

## Segurança

O protocolo é sem autenticação e sem criptografia. Qualquer dispositivo capaz de alcançar a porta TCP na LAN pode tentar conectar. A descoberta UDP não autentica a identidade do anfitrião. A versão atual deve ser usada apenas em redes confiáveis.

## Limitações funcionais atuais

- Sem relógio compartilhado, timestamps de reprodução ou correção de drift.
- Sem reconexão automática após perda da conexão.
- Sem comandos remotos de play/pause/seek; o controle implementado agora é o volume individual e a remoção do participante.
- A captura ao vivo empacota PCM em blocos de aproximadamente 10 ms. Cada participante mantém uma fila curta (até oito blocos de áudio); em congestionamento, o bloco mais antigo é descartado para priorizar áudio recente, em vez de acumular atraso.
- O receptor solicita `AudioTrack.PERFORMANCE_MODE_LOW_LATENCY` e reduz o buffer efetivo para o mínimo seguro estimado. O modo é apenas uma solicitação ao Android e pode ser ignorado pelo hardware/rota; buffers menores também podem causar cortes se o Wi-Fi oscilar.
- O caminho de arquivo ainda não normaliza todas as possíveis taxas de amostragem e layouts de canal para o formato PCM declarado.
- A captura ao vivo usa AudioPlaybackCaptureConfiguration com usages MEDIA, GAME e UNKNOWN. Não seleciona fonte de microfone. O Android exige RECORD_AUDIO como permissão de acesso à API, e o player de origem precisa permitir captura; usos incompatíveis e conteúdo protegido podem resultar em silêncio.
- O loop de captura calcula RMS do PCM e atualiza o estado da Party para indicar se o sinal de playback interno foi detectado.
- O controle de volume atua no AudioTrack do receptor, não altera o volume físico do aparelho anfitrião.
