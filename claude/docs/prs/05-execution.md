# PR 05: Execução

## O que muda
Os casos de uso da startup e da equipe, o executor de uma run, o worker que consome a fila e a conferência das citações.

## Por quê
É a parte que liga as portas: transforma "iniciar agente" em uma entrega conferida, com gasto limitado e decisão humana.

## Como funciona
1. `start` trava a venture, confere run ativa, dependências aprovadas e orçamento, grava a run com as entradas aprovadas e, depois do commit, acorda o worker.
2. O `RunWorker` pega a run e a executa em uma thread virtual. Outra thread renova os leases e encerra as vencidas.
3. O `DefaultRunExecutor` monta o prompt e chama o modelo. A `RunSession` confere lease, custo e teto antes de cada chamada, grava o custo depois dela e numera as fontes (`S1`, `S2`).
4. As citações são conferidas, e entrega, fontes e mudança de estado entram na mesma transação.
5. A pessoa aprova ou pede mudanças.

## Decisões

### Aprovação e indexação
Embeddings usam rede, então a indexação acontece fora de transação e **antes** de gravar `APPROVED`.

- Se a indexação falha, a run continua em `AWAITING_REVIEW`, a pessoa vê `approval.index_failed` e pode aprovar de novo. Não existe aprovada sem índice.
- Enquanto a run não está aprovada, a busca ignora o documento dela (filtro por status na área de conhecimento). Um processo que morre entre indexar e aprovar não vaza a entrega, e a aprovação seguinte substitui o índice.
- Se alguém pede mudanças durante a indexação, o pedido vence: a aprovação encontra o novo estado, remove o índice e devolve `run.invalid_transition`.
- Dois cliques em aprovar resultam em uma aprovação só. O segundo não é erro.
- Uma revisão nova aprovada tira a anterior de `APPROVED` e da base na mesma transação. A anterior fica em `CHANGES_REQUESTED`, o único estado do domínio para "deixou de valer".

### Execução
- `finish` só grava se o worker ainda é dono do lease. Sem isso, tudo o que seria salvo volta atrás.
- `interrupt` só encerra a run se o lease continua vencido, porque ela pode ter sido renovada entre a leitura e a escrita.
- Run vencida vira `FAILED/INTERRUPTED` e não recomeça sozinha: repetir gasta dinheiro.
- O teto é relido a cada chamada. Aumentar o valor vale para a run em andamento.
- O custo é gravado mesmo com a thread interrompida, porque o provedor já cobrou.
- A tela recebe um texto fixo por motivo de parada. A mensagem original pode conter dado sensível e fica só no log.
- A versão de prompt gravada é a que rodou, não a do momento em que a run entrou na fila.
- Repetir uma run que falhou ou foi cancelada mantém o comentário da revisão pendente.
- `publish` é sempre o último passo da transação, porque segura uma trava por venture.

### Fontes e citações
- A mesma localização recebe a mesma referência, e os textos lidos nela são somados. Uma busca sem texto passa a ter texto quando a página é aberta.
- Trechos da base chegam ao modelo dentro de `<source ref="S1">`. Uma marca `source` escrita no documento é desarmada com um caractere invisível, que a conferência ignora.
- A comparação ignora caixa, espaços, tipo de aspas e de hífen. Reticências dividem o trecho, e as partes precisam aparecer na ordem.
- Cada parte precisa de ao menos 10 letras ou dígitos.
- O trecho não pode cortar palavra ou número: "5 milhões" não é comprovado por "25 milhões" nem por "2,5 milhões".

### Desatualizada
Uma run está desatualizada se uma entrada deixou de ser a aprovada ou se a aprovada dessa entrada também está desatualizada. No quadro, o agente mostra a situação da run ativa ou, sem ela, da aprovada.

### Consultas
O quadro faz 4 leituras de porta e o detalhe da run faz 7, qualquer que seja o número de runs. `startReady` insere uma linha por agente pronto, limitado pelo tamanho do catálogo.

## Configuração
| Propriedade | Padrão | Uso |
|---|---|---|
| `crew.worker.enabled` | `true` | liga o worker neste processo |
| `crew.worker.concurrency` | `4` | runs simultâneas |
| `crew.worker.poll-interval` | `2s` | busca sem aviso, para runs criadas por outro processo |
| `crew.worker.lease` | `2m` | prazo da run, renovado a cada terço |
| `crew.worker.recovery-interval` | `30s` | intervalo para encerrar vencidas |
| `crew.worker.shutdown-grace` | `25s` | espera no desligamento antes de interromper |
| `crew.worker.max-backoff` | `30s` | espera máxima quando o banco falha |

## Como testar
`./mvnw verify`

## Limites
- Uma chamada com custo desconhecido bloqueia a startup inteira, inclusive quando a causa foi uma queda de conexão. A liberação está em [09-reported-cost.md](09-reported-cost.md).
- Se a última chamada tem custo desconhecido, a entrega já paga é mantida e o gasto aparece como parcial. O bloqueio vale a partir da próxima.
- Se o banco falha ao salvar a entrega, ela se perde, embora o custo esteja registrado.
- O desligamento pode demorar até 30 segundos com run em andamento. O contêiner precisa de prazo maior que isso.
- A conferência prova que o trecho está na fonte, não que ele sustenta a afirmação. Reticências ainda podem omitir uma negação.
- O aviso imediato só alcança o worker do mesmo processo. Os outros dependem da busca periódica.
