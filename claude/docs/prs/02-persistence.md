# PR 02: Persistência

## O que muda
Implementa em `crew-infrastructure`, com `JdbcClient`, as portas de venture, execução, entrega, fonte, evento, custo, usuário e transação. `PersistenceConfig` monta os beans. O módulo também publica um test-jar com `TestDatabase` e `QueryCounter`, usado pelos testes das outras partes.

## Por quê
A equipe roda em paralelo, com vários workers e uma pessoa clicando ao mesmo tempo. As garantias precisam estar no banco: quem pega a execução, quem pode encerrá-la e em que ordem os eventos aparecem.

## Como funciona
1. `CrewService` abre a transação, trava a venture com `lockOwned` e insere a execução com suas entradas em um só comando.
2. O worker chama `claimNext`, que escolhe a mais antiga da fila, pula as que outro worker está pegando e devolve a execução já em `RUNNING`, com lease.
3. Enquanto trabalha, o worker renova o lease. `finish` só grava se ele ainda for o dono, e `interrupt` só grava se o lease venceu. `update` só grava se o status for o esperado.
4. Cada mudança publica um evento na mesma transação. Os assinantes são avisados depois do commit.
5. As telas leem o quadro, o histórico e a lista de ventures com uma consulta cada.

## Decisões
- **Trava de venture com `FOR NO KEY UPDATE`.** Duas transações continuam uma esperando a outra. Um `FOR UPDATE` também bloquearia a chave estrangeira de quem insere evento ou custo, e poderia causar deadlock com um worker publicando.
- **Uma trava consultiva por venture ao publicar.** O número do evento é reservado antes do commit. Sem a trava, o evento 6 poderia aparecer antes do 5, e quem já leu até o 6 nunca veria o 5. A trava vale até o fim da transação, por isso `publish` deve ser o último comando dela.
- **O aviso em memória é um sinal.** Dois avisos quase simultâneos podem chegar trocados. A leitura por `after` é ordenada e completa.
- **Conflito vira regra.** Os índices únicos viram `run.already_active`, `run.already_approved` e `run.revision_conflict`, sem expor erro de SQL.
- **Custo parcial explícito.** Se alguma chamada não tem preço, o valor vem marcado como parcial. `VentureOverview` ganhou `spentPartial` para isso.
- **Agregação antes da junção.** Custos e contagens são somados por chave em subconsultas separadas, então uma tabela não multiplica as linhas da outra.
- **Caractere nulo é removido** de entregas, fontes, eventos, comentários e detalhes de falha. O Postgres o recusa, e uma entrega já paga seria perdida.

## Como testar
```bash
CREW_TEST_JDBC_URL=jdbc:postgresql://localhost:55433/crew_test ./mvnw verify
```
`TestDatabase` apaga e recria o schema `public` do banco indicado. Ele recusa banco cujo nome não comece com `crew_`.

Os testes cobrem disputa real entre 8 workers por 40 execuções, decisões simultâneas, troca de dono, leitura contínua de eventos com 8 escritores, isolamento por dono e contagem de consultas com 1 e 50 linhas.

## Limites
- Os assinantes ficam em memória. Com mais de um processo, um não avisa os assinantes do outro.
- O assinante roda na thread de quem publicou, então não pode bloquear.
- Uma execução colocada em `RUNNING` por outro caminho que não `claimNext` fica sem lease e não é recuperada.
- O banco guarda microssegundos. Um horário com nanossegundos volta arredondado.
- A paginação usa `OFFSET`, suficiente para a quantidade de ventures de uma pessoa.
