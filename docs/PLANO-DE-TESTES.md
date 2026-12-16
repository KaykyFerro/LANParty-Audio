# Plano de testes manual

Os testes unitários verificam o cabeçalho, os frames PCM e os frames de controle LPA2. A integração de áudio e rede ainda precisa ser exercitada em aparelhos físicos.

## Rede e descoberta

- [ ] Dois aparelhos Android no mesmo Wi-Fi: anfitrião aparece na busca.
- [ ] Três ou mais aparelhos: todos recebem o mesmo anúncio.
- [ ] Party encerrada: deixa de aparecer após nova busca.
- [ ] Rede de convidados com isolamento: a aplicação informa ausência de resultados sem travar.
- [ ] Busca manual por IP funciona quando broadcast é bloqueado.
- [ ] VPN ativa não causa seleção de endereço incorreto.

## Conexão e identificação

- [ ] Entrar a partir de uma Party encontrada.
- [ ] Entrada manual por IPv4.
- [ ] Conectar à porta errada: a tentativa termina com erro/timeout, sem ficar em "Conectando".
- [ ] Anfitrião desligado durante a negociação: o receptor apresenta erro e libera a tela.
- [ ] Depois da negociação LPA2, o receptor muda o status para "Conectado".
- [ ] O anfitrião lista o nome e IP do aparelho conectado.
- [ ] Fechar o receptor remove o aparelho da lista do anfitrião.
- [ ] Atualizar ambos os aparelhos para a versão que suporta LPA2.

## Controles do anfitrião

- [ ] Alterar o volume de um receptor para 100%, 50% e 0%.
- [ ] Confirmar que o volume de um receptor não altera os demais.
- [ ] Remover um receptor e confirmar que os outros continuam tocando.
- [ ] Conectar e remover vários aparelhos em sequência.
- [ ] Arrastar o slider repetidamente enquanto há áudio sendo transmitido.
- [ ] Repetir os testes no modo de captura ao vivo e no modo de arquivo local.

## Captura ao vivo

- [ ] Android 10 ou superior: solicitar RECORD_AUDIO (permissão exigida para playback capture) e autorização de MediaProjection.
- [ ] Confirmar na interface que a origem é o áudio reproduzido no aparelho, não microfone.
- [ ] Cancelar a autorização: Party não inicia.
- [ ] App de música que permite captura: áudio chega aos receptores.
- [ ] App que bloqueia captura: o anfitrião mostra que não há sinal de playback capturável, sem recorrer ao microfone.
- [ ] App de mídia permitido: o anfitrião mostra sinal detectado e os receptores reproduzem o áudio interno.
- [ ] Confirmar que a captura não recebe som ambiente do microfone.
- [ ] Encerrar a autorização pelo indicador do Android: serviço e socket são encerrados.
- [ ] Tela apagada no anfitrião: captura continua enquanto o serviço em primeiro plano estiver ativo.

## Receptor

- [ ] Perda do Wi-Fi: cliente encerra de maneira controlada e informa desconexão.
- [ ] Tela apagada no receptor: verificar se o Android suspende a reprodução (limitação atual).
- [ ] Conectar mais de um receptor e observar cortes/atraso entre aparelhos.
- [ ] Confirmar que os comandos remotos alteram somente o volume do receptor selecionado.

## Arquivos locais

- [ ] MP3 estéreo 48 kHz.
- [ ] MP3 44,1 kHz.
- [ ] Arquivo mono.
- [ ] FLAC/WAV em diferentes taxas de amostragem.
- [ ] Arquivo sem faixa de áudio ou formato não suportado.

## Informações a registrar

Para cada teste, anote modelo dos aparelhos, versão do Android, roteador, tipo de conexão, resultado, latência percebida e logs do Logcat. Remova endereços públicos e dados pessoais antes de compartilhar os logs.
