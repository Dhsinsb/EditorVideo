# Arquitetura

Kotlin + Android Views, Media3 (ExoPlayer para a prévia, Transformer para exportar), Vosk para fala.
Tudo é processado no aparelho.

| Arquivo | Papel |
|---|---|
| Modelo.kt | projeto, linha do tempo, legendas (lógica pura, testada) |
| Automacao.kt | estilos, escolha de trechos, comandos de texto (testada) |
| Audio.kt | decodificação, silêncios e volume |
| Legendas.kt | reconhecimento de fala |
| Exportador.kt | montagem e exportação |
| Timeline.kt / MainActivity.kt | interface |

As legendas guardam o tempo do vídeo original, por isso continuam certas após cortes.

## Internet
Só para baixar o modelo de voz (uma vez). Nenhum vídeo é enviado.

## Próximas etapas
1. Exportação em segundo plano; filtros na prévia; miniaturas na timeline.
2. Sincronizar cortes com a batida; baixar o volume da música durante a fala.
3. Detecção de cenas e rostos (ML Kit) para enquadramento vertical.
4. Sobreposição de vídeo, stickers, congelar quadro, zoom, mais transições, 4K.
5. Redução de ruído, remoção de fundo, separação de voz (exigem modelos extras).
6. Assistente com IA em linguagem livre (exige API externa paga e consentimento).

## Limitações atuais
A "automação" usa o volume do áudio e regras fixas; não entende o conteúdo da imagem.
Não há biblioteca de músicas (depende de licenças): use arquivos próprios.
