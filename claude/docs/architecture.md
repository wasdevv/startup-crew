# Arquitetura

O fundador descreve uma ideia (`Venture`). Uma equipe de agentes trabalha nela seguindo um grafo de dependências. Cada execução (`AgentRun`) produz uma entrega (`Deliverable`) que uma pessoa aprova ou devolve. Só entregas aprovadas alimentam os agentes seguintes.

## Módulos

| Módulo | Contém | Pode depender de |
|---|---|---|
| `crew-domain` | Regras e tipos, só JDK | nada |
| `crew-application` | Casos de uso e portas (`application.port`) | `crew-domain` |
| `crew-infrastructure` | Postgres, fila, LLM, embeddings, extração de texto, catálogo em arquivo | `crew-application` |
| `crew-web` | Spring Boot, telas, SSE, segurança e montagem dos beans | todos |

O Maven impede a dependência invertida entre módulos. O `ArchitectureTest` impede o resto, como um framework entrar no domínio ou um controller acessar a infraestrutura.

## Fluxo de uma execução

1. `CrewService.start` trava a venture, confere dependências aprovadas e cria a `AgentRun` em `QUEUED`, gravando em `run_inputs` quais execuções aprovadas a alimentam.
2. Um worker chama `RunRepository.claimNext` (`FOR UPDATE SKIP LOCKED`), que passa a execução a `RUNNING` com um prazo (lease) renovado enquanto ela trabalha.
3. `RunExecutor` monta o prompt e chama `AgentModel.execute`. Antes de cada chamada ao modelo, `Session.beforeCall` confere o teto de gasto. Depois, `afterCall` grava o custo.
4. O modelo usa ferramentas. Todo texto lido vira uma `Source` com referência (`S1`, `S2`).
5. A entrega volta com citações `UNCHECKED`. A aplicação confere se a fonte existe e se o trecho citado está nela.
6. A execução vai a `AWAITING_REVIEW`. Aprovar indexa a entrega na base de conhecimento. Pedir mudanças cria a revisão seguinte com o comentário.

## Invariantes

- Custo desconhecido não é zero. Sem preço para o modelo, a execução para com `COST_UNKNOWN`. Só o valor informado por uma pessoa libera a startup, e ele fica em coluna separada do custo medido.
- O teto é conferido antes de cada chamada. Com N agentes em paralelo, o gasto pode passar do teto em no máximo N chamadas.
- Um `FACT` sem citação `VERIFIED` aparece como não comprovado. Ele nunca é escondido nem promovido.
- Texto de documento ou da web é dado. Ele entra delimitado e nunca vira instrução.
- Transações não ficam abertas durante chamada de rede.
- Toda leitura pedida pela tela passa por `ownerId`.
- Existe no máximo uma execução ativa e uma aprovada por agente em cada venture. O banco garante isso com índices únicos parciais.
- Uma execução está desatualizada quando algum dos seus `inputs` deixou de ser a versão aprovada.
