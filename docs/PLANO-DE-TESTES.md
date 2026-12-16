# Plano de testes manual

Os testes unitários atuais verificam o enquadramento do protocolo. A integração de áudio e rede ainda precisa ser exercitada em dispositivos físicos.

## Rede e descoberta

- [ ] Dois aparelhos Android no mesmo Wi-Fi: anfitrião aparece na busca.
- [ ] Três ou mais aparelhos: todos recebem o mesmo anúncio.
- [ ] Party encerrada: deixa de aparecer após o período de anúncios e nova busca.
- [ ] Rede de convidados com isolamento: a aplicação apresenta a ausência de resultados sem travar.
- [ ] Busca manual por IP funciona quando broadcast é bloqueado.
- [ ] VPN ativa não causa seleção de endereço incorreto.

## Captura ao vivo

- [ ] Android 10 ou superior: solicitar RECORD_AUDIO e autorização de MediaProjection.
- [ ] Cancelar a autorização: Party não inicia.
- [ ] App de música que permite captura: áudio chega ao receptor.
- [ ] App que bloqueia captura: erro/ausência de áudio é tratado sem crash.
- [ ] Encerrar a autorização pelo indicador do Android: serviço e socket são encerrados.
- [ ] Tela apagada no anfitrião: captura continua enquanto o serviço em primeiro plano estiver ativo.

## Receptor

- [ ] Conexão manual por IPv4.
- [ ] Entrada a partir de resultado encontrado.
- [ ] Perda do Wi-Fi: cliente encerra de maneira controlada.
- [ ] Tela apagada no receptor: verificar se o Android suspende a reprodução (limitação atual).
- [ ] Conectar mais de um receptor e observar cortes/atraso entre aparelhos.

## Arquivos locais

- [ ] MP3 estéreo 48 kHz.
- [ ] MP3 44,1 kHz.
- [ ] Arquivo mono.
- [ ] FLAC/WAV em diferentes taxas de amostragem.
- [ ] Arquivo sem faixa de áudio ou formato não suportado.

## Informações a registrar

Para cada teste, anote modelo do aparelho, versão do Android, roteador, tipo de conexão, resultado, latência percebida e logs do Logcat. Remova endereços públicos e dados pessoais antes de compartilhar os logs.
