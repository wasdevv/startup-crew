# PR 06: Equipe e prompts

## O que muda
A equipe do departamento "idea" passa a existir em arquivos: `problem-scout`, `buyer-calls`, `market-size`, `rival-check` e `go-or-no-go`. Um leitor valida o catálogo na subida, um renderizador monta o prompt e um avaliador confere entregas em todo build.

## Por quê
Os prompts são a parte do produto que mais vai mudar. Em arquivos, dá para editar, comparar e criar agentes sem recompilar regras em Java.

## Como funciona
1. `FileAgentCatalogSource` lê a pasta embutida ou a de `crew.prompts.directory`, valida tudo e calcula a versão de cada prompt.
2. `problem-scout` roda primeiro. `buyer-calls`, `market-size` e `rival-check` dependem dele e podem rodar juntos. `go-or-no-go` recebe as quatro entregas e decide.
3. `TemplatePromptRenderer` entrega um system fixo por agente e uma task com data, ideia, preferências, entregas aprovadas e revisão.

## Decisões
- Dados variáveis são recusados no system. Isso mantém o texto idêntico e o cache útil.
- Substituição em passagem única, sem template engine. O texto do fundador nunca é interpretado como variável.
- Todo `<` dos dados é escapado, em vez de só as nossas tags. É mais simples e não depende de prever variações.
- As entregas anteriores entram sem as referências antigas, porque o S1 de outra execução não é o S1 desta. Para citar, o agente busca de novo.
- Um fato sem citação verificada chega ao próximo agente marcado como não comprovado.
- A versão junta agente, número declarado e hash do conteúdo, para saber qual prompt gerou cada entrega mesmo se alguém esquecer de mudar o número.
- `promptVersion` é inteiro porque `1.10` em YAML vira `1.1`.
- A pasta externa substitui a embutida inteira. Misturar as duas deixaria dúvida sobre qual arquivo vale.
- Sem transcrição, `buyer-calls` entrega só roteiro e perguntas.
- A avaliação fica nos testes do módulo web, o único que enxerga prompts e modelo juntos.

## Como testar
`./mvnw verify`. A avaliação com o modelo real é opcional, gasta dinheiro e está descrita na documentação de prompts.

## Limites
- Os prompts ainda não foram avaliados com o modelo real.
- O avaliador reconhece entrevista inventada por frases típicas, e não por significado.
- Numa revisão, o agente recebe a versão anterior sem os endereços das fontes e precisa pesquisá-las de novo.
- Mudança nos arquivos só vale depois de reiniciar.
