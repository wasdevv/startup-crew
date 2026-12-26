# Prompts

Cada agente é uma pasta. Mudar o comportamento de um agente ou criar outro não exige código Java.

```
crew-infrastructure/src/main/resources/agents/
  _shared/            textos comuns, incluídos com {{shared.nome-do-arquivo}}
  problem-scout/
    agent.yaml        configuração
    system.md         papel, método e critério de qualidade
    task.md           dados desta execução e o pedido
```

## Configuração do agente (`agent.yaml`)

O nome da pasta é o identificador do agente. Todos os campos são obrigatórios, e campo desconhecido é erro.

| Campo | O que faz |
|---|---|
| `department` | Grupo em que o agente aparece. Hoje só existe `idea` |
| `position` | Ordem na tela e nas entregas recebidas. Não define a ordem de execução |
| `name` | Nome mostrado, também disponível no prompt como `{{agent.name}}` |
| `mission` | Uma frase sobre o papel, também disponível como `{{agent.mission}}` |
| `dependsOn` | Agentes que precisam ter entrega aprovada antes. Quem tem as mesmas dependências pode rodar em paralelo |
| `tools` | `search_knowledge`, `web_search`, `web_fetch`. Lista vazia é `[]` |
| `effort` | Quanto o modelo raciocina: `low`, `medium`, `high`, `xhigh`, `max`. Mais esforço custa mais |
| `maxTurns` | Máximo de respostas do modelo em uma execução |
| `promptVersion` | Número inteiro que você aumenta quando a mudança é relevante |
| `decides` | `true` faz a entrega trazer GO, NO_GO ou NEEDS_EVIDENCE |

## Variáveis

| Variável | Onde | Conteúdo |
|---|---|---|
| `{{shared.x}}` | system e task | Texto de `_shared/x.md`, que não pode ter variáveis |
| `{{agent.name}}`, `{{agent.mission}}` | system e task | Valores do `agent.yaml` |
| `{{venture}}` | task, obrigatória | Nome, mercado e ideia |
| `{{preferences}}` | task, obrigatória | Instruções extras do fundador |
| `{{review}}` | task, obrigatória | Comentário da revisão e versão anterior |
| `{{inputs}}` | task, obrigatória com dependências | Entregas aprovadas |
| `{{today}}` | task, opcional | Data atual |

As variáveis de execução são recusadas no `system.md`. Assim ele é igual em todas as execuções do agente e o cache do provedor funciona.

A substituição passa uma vez pelo texto. Se o fundador escrever `{{today}}` na ideia, isso continua sendo texto. Os dados entram em tags, como `<venture>`, e todo `<` do conteúdo vira `&lt;`, para que ninguém consiga fechar o bloco. Isso reduz a chance de uma ordem escondida em um dado ser obedecida, mas não a elimina.

## Editar um prompt

1. Altere o `.md` ou o `agent.yaml`. Explique o objetivo e o que é um bom resultado. O formato da entrega já é imposto pelo schema e não precisa ser descrito.
2. Aumente `promptVersion` se a mudança for relevante.
3. Rode `./mvnw verify`. O catálogo é carregado inteiro, e o erro diz o arquivo e o campo.
4. Reinicie a aplicação. Os arquivos são lidos só na subida.

A versão gravada em cada execução tem a forma `problem-scout/1-754f0d39`: agente, número declarado e início do hash. O hash cobre os textos já com as inclusões, as dependências, as ferramentas, o esforço, o máximo de rodadas e `decides`. Mudar um arquivo de `_shared` muda a versão de todos que o incluem. O hash não cobre o código que formata os dados nem o modelo usado.

## Criar um agente

1. Crie a pasta com os três arquivos. O nome usa letras minúsculas, números e hífen.
2. Em `dependsOn`, use nomes de pastas existentes. Ciclo ou nome errado impede a subida.
3. Comece o `system.md` pelos textos de `_shared`. Inclua `{{shared.web-research}}` só se o agente tiver ferramentas da web.
4. Acrescente casos em `crew-web/src/test/resources/evals` e ajuste o teste que lista a equipe embutida.

## Usar uma pasta externa

`crew.prompts.directory=/caminho/agents`, ou `CREW_PROMPTS_DIRECTORY`, substitui o catálogo embutido inteiro. Copie a pasta toda, com `_shared`, antes de editar. Arquivos ocultos e outros formatos são ignorados. Quem escreve nessa pasta controla os agentes, então restrinja a permissão de escrita.

Remover ou renomear um agente que já tem execuções gravadas deixa essas execuções sem definição no catálogo.

## Avaliação

`DeliverableEvaluator` confere o que dá para conferir sem outro modelo: campos preenchidos, `FACT` com citação, trecho presente na fonte, métrica com base, decisão presente só em quem decide e nenhuma entrevista relatada quando não há transcrição. A última regra procura frases como "os entrevistados disseram", então uma invenção escrita de outra forma pode passar.

- `evals/deliverables`: entregas prontas, boas e ruins, com os problemas esperados. Testam o avaliador em todo build, sem rede. Não medem a qualidade dos prompts.
- `evals/live`: cenários para o modelo real. Em todo build um modelo falso confirma que eles carregam e são julgados.

Para rodar os cenários com o modelo real, o que gasta dinheiro:

```bash
CREW_EVAL_LIVE=true CREW_EVAL_MAX_CENTS=100 ANTHROPIC_API_KEY=... \
  ./mvnw verify -pl crew-web -am -Dtest=LivePromptEvaluationIT -Dsurefire.failIfNoSpecifiedTests=false
```

O teto, em centavos na moeda da tabela de preços do modelo, vale para cada cenário e é conferido antes de cada chamada, então a última pode ultrapassá-lo. Custo desconhecido interrompe a avaliação. A saída mostra versão, custo e entrega. Não é preciso banco. Rode antes e depois de mudar um prompt, mais de uma vez, porque a resposta varia.
