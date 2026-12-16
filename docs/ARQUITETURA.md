# Arquitetura técnica

## Visão geral

O LanParty é um aplicativo Android sem backend. O anfitrião abre um socket TCP de áudio e anuncia a Party em broadcast UDP. Os participantes escutam os anúncios, selecionam uma Party e conectam-se ao endereço do anfitrião.

```mermaid
flowchart LR
    H[Android anfitrião]
    CAP[AudioPlaybackCapture / MediaProjection]
    FILE[MediaExtractor / MediaCodec]
    TCP[Servidor TCP :39741]
    UDP[Anúncio UDP :39742]
    FIND[PartyBrowser]
    CLIENT[PartyClient / AudioTrack]
    R[Android receptor]

    H --> CAP --> TCP
    H --> FILE --> TCP
    H --> UDP
    UDP --> FIND --> CLIENT
    TCP --> CLIENT --> R
```

## Descoberta

O anfitrião envia um datagrama UDP broadcast aproximadamente a cada 1,2 segundo:

```text
LANPARTY|1|<party-name>|<tcp-port>
```

O receptor abre um socket UDP na porta 39742 durante uma janela de busca (cinco segundos por padrão), valida os campos básicos e agrupa as respostas pelo endereço IPv4 de origem.

O mecanismo depende do domínio de broadcast local. Redes com isolamento de clientes ou filtros de broadcast podem impedir a descoberta.

## Transporte de áudio

O TCP na porta 39741 usa o seguinte enquadramento:

1. Cabeçalho binário com magic `LPA1`, taxa de amostragem declarada, número de canais e profundidade de bits.
2. Repetições de blocos: tamanho de 32 bits seguido pelos bytes PCM.

Os inteiros de enquadramento são escritos por DataOutputStream (big-endian). O payload PCM é produzido/consumido como PCM little-endian conforme o formato de áudio Android.

O cabeçalho atual declara 48 kHz, dois canais e 16 bits. O caminho de arquivo não normaliza todas as possíveis taxas e layouts de canal para esse formato; isso precisa ser corrigido antes de prometer compatibilidade ampla com arquivos.

## Ciclo de vida

- A captura ao vivo roda em AudioPlaybackService como serviço em primeiro plano do tipo mediaProjection.
- O receptor atual roda em uma thread iniciada pela Activity e ainda não possui serviço de reprodução próprio.
- A transmissão de arquivo é iniciada pela Activity e ainda não tem serviço dedicado.

## Segurança

O protocolo é sem autenticação e sem criptografia. Qualquer dispositivo capaz de alcançar a porta TCP na LAN pode tentar conectar. A descoberta UDP não autentica a identidade do anfitrião. A versão atual deve ser usada apenas em redes confiáveis.

## Limitações funcionais atuais

- Sem relógio compartilhado, timestamps de reprodução ou correção de drift.
- Sem reconexão automática.
- Sem comandos de play/pause/seek ou controle remoto de volume.
- A fila de cada participante da captura ao vivo é limitada; clientes congestionados são removidos.
- A captura de reprodução depende das permissões do Android e da política do aplicativo emissor.
