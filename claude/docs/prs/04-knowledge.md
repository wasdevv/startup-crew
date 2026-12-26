# PR 04: Base de conhecimento

## O que muda
A pessoa envia PDF, TXT ou MD para a venture, e os agentes encontram os trechos por busca híbrida. Entregas aprovadas entram na mesma base.

## Por quê
Um agente só pode citar o que leu. A base dá a ele trechos com localização (página ou seção) que viram `Source` e podem ser conferidos.

## Como funciona
1. `upload` confere a posse da venture, limpa o nome e valida o tipo pelo conteúdo. PDF precisa do cabeçalho `%PDF-`. TXT e MD não podem ter bytes de controle.
2. O texto sai do PDF página a página e do Markdown seção a seção, com o caminho dos títulos (`Mercado › Preço`).
3. `TextChunker` corta em até 1200 caracteres, de preferência em fim de frase, e repete até 200 do trecho anterior. Um trecho nunca mistura duas páginas ou seções.
4. Os embeddings são calculados sem transação aberta. Só depois documento e trechos são gravados juntos, em batch.
5. `search` calcula tudo em uma consulta: cosseno e cobertura de termos de cada trecho da venture, duas listas ordenadas e a fusão por Reciprocal Rank Fusion (k = 60).

## Decisões
- **Busca exata, sem HNSW.** O índice vetorial é global: ele devolve os vizinhos mais próximos entre todas as ventures e o filtro vem depois. No teste com três ventures, o plano leu 17 linhas para achar 8 e descartou o resto. Com muitas ventures, a lista viria incompleta. O iterative scan do pgvector ameniza, mas ainda é aproximado e tem teto de linhas. Como toda busca é de uma venture só, a consulta percorre os trechos dela e nunca perde resultado.
- **A V3 remove os índices HNSW e GIN**, que essa consulta não usa. Com 15 mil trechos eles somavam 68 MB e eram atualizados a cada envio.
- **Termos por cobertura.** O full-text do Postgres exige todas as palavras, o que falha com perguntas em linguagem natural. Aqui o trecho entra se tiver ao menos 60% dos termos da consulta.
- **Limiar de similaridade por modelo.** 0,60 no `nomic-embed-text` e 0,12 no `hashing`. Em 5 textos e 10 perguntas, as sem relação ficaram no máximo em 0,558 no `nomic-embed-text`, e 4 das 5 com relação ficaram acima de 0,69. Sem resultado acima dos limites, a busca devolve lista vazia.
- **Hash inclui o modelo de embeddings.** Reenviar o mesmo arquivo devolve o existente. Depois de trocar de modelo, reenviar indexa de novo. Nas entregas o hash inclui a execução, então revisões iguais não colidem.
- **Corrida resolvida pelo banco.** `save` usa `ON CONFLICT DO NOTHING` e devolve `false` a quem perdeu, que então lê o vencedor.
- **Trocar o índice de uma execução é serializado.** `replaceByRun` trava primeiro a venture (`FOR KEY SHARE`) e depois a execução, a mesma ordem de quem aprova. Assim dois cliques, ou uma indexação junto de uma remoção, esperam em vez de falhar ou entrar em deadlock.
- **Entrega só aparece se a execução está `APPROVED`.** Ela é indexada antes de a aprovação ser gravada: se os embeddings falham, nada é aprovado sem índice.
- **Afirmação sem prova continua marcada.** O texto indexado diz "Não comprovado", para outro agente não a ler como fato.
- **`hashing` é o padrão.** Funciona sem rede e é determinístico, mas só reconhece palavras em comum. Para sinônimos, use `ollama`.

## Configuração
`crew.knowledge.*`: `embeddings` (`hashing`), `ollama-url` (`http://127.0.0.1:11434`), `ollama-model` (`nomic-embed-text`), `ollama-timeout` (`60s`), `max-file-size` (`10MB`), `max-pages` (`300`), `max-chunks` (`1000`), `chunk-size` (`1200`), `chunk-overlap` (`200`), `search-limit` (`8`), `min-similarity` (vazio = valor do modelo), `min-term-coverage` (`0.6`).

## Como testar
```bash
CREW_TEST_JDBC_URL=jdbc:postgresql://localhost:55433/crew_test ./mvnw verify
```
`CREW_OLLAMA_URL=http://127.0.0.1:11434` liga também o teste com o modelo real.

## Limites conhecidos
- A busca cresce com os trechos da venture: cerca de 180 ms com 5 mil trechos, medidos com a máquina ocupada por outras tarefas.
- O envio é síncrono. Com Ollama em CPU, também com a máquina ocupada, cada trecho cheio levou cerca de 0,7 s. Um arquivo no limite de 1000 trechos passaria de dez minutos. Para uso real com Ollama, reduza `max-chunks` ou use GPU.
- Os limiares vieram de uma amostra pequena. Consulta curta com sigla, como "CAC e payback", ficou abaixo do limiar no `nomic-embed-text`.
- O full-text diferencia acentos: "preco" não encontra "preço" por ele. O `hashing` ignora acentos.
- Sem OCR: PDF digitalizado como imagem é recusado com explicação.
- Trocar de modelo esconde da busca os documentos antigos até serem reenviados. O registro antigo continua na lista.
