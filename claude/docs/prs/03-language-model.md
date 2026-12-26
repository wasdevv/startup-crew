# PR 03: Modelo de linguagem

## O que muda
Implementa a porta `AgentModel` de duas formas: um modo simulado, que é o padrão e não usa rede, e o provedor real, pelo SDK oficial. Inclui a tabela de preços e a configuração `crew.llm.*`.

**Nunca houve chamada real ao provedor.** Todos os testes usam um servidor HTTP local que devolve SSE no formato descrito na documentação do SDK. O primeiro uso com chave precisa ser acompanhado.

## Por quê
A aplicação não conhece mensagens, ferramentas nem preços do provedor. Ela entrega um `Request` e recebe uma `Deliverable`. O modo simulado permite abrir o produto inteiro sem chave e sem gasto.

## Como funciona
1. `AnthropicAgentModel` envia o prompt e lê a resposta em streaming.
2. Se o modelo pede `search_knowledge`, a sessão faz a busca. Todos os resultados do turno voltam em uma única mensagem.
3. `web_search` e `web_fetch` rodam no provedor. Cada resultado vira fonte `WEB_RESULT`, e cada página lida vira `WEB_PAGE` com texto.
4. Se o provedor pausa o turno, a resposta volta ao histórico e o pedido é reenviado.
5. No fim, o JSON vira `Deliverable` com citações `UNCHECKED`.

O histórico só cresce. O provedor recusa conversas com mensagem, ferramenta ou prompt anterior alterado, e o cache também depende disso.

## Decisões

**Referências da web.** O modelo não vê o `S1` de uma busca feita no servidor do provedor. Ele cita a URL, e o adaptador a troca pela referência. URL que nunca apareceu fica como veio, e a conferência a marca como fonte inexistente. As ferramentas são chamadas direto pelo modelo (`allowed_callers: direct`), e não por código no servidor, para que os resultados apareçam na resposta.

**Uma conferência de orçamento por chamada HTTP.** A repetição automática do SDK fica desligada, porque repetiria sem passar por `beforeCall`. O adaptador repete 429, 5xx, 529 e conexão que nunca abriu. Não repete quando o limite mensal acabou nem quando o provedor pede mais de 30 segundos de espera.

**Resposta perdida tem custo desconhecido.** Se a conexão cai depois do envio, não há como saber o que foi cobrado. `afterCall` recebe custo vazio e a chamada não é repetida.

**Última rodada.** As ferramentas continuam declaradas, porque removê-las alteraria o histórico, mas `tool_choice: none` impede novas chamadas. Se ainda houver ferramenta do servidor sem resposta, a rodada segue normal, porque a documentação não diz se o provedor aceita essa combinação.

**Recusa.** O pedido autoriza o provedor a tentar um segundo modelo. O custo soma cada tentativa pelo preço do modelo que a fez. O que o primeiro modelo pensou ou pediu antes da troca não volta ao histórico, como a documentação exige.

**Formato falho.** Uma nova tentativa com o mesmo histórico. Na segunda falha, `INVALID_OUTPUT`.

**Erros.** A mensagem traz status, tipo e número do pedido. A exceção original não é anexada, porque pode repetir partes do conteúdo enviado.

## Preços
`llm/model-pricing.json`, em micros de dólar por milhão de tokens, com versão. Escrita de cache custa 1,25x a entrada em 5 minutos e 2x em 1 hora. Frações são arredondadas para cima.

A busca na web custa US$ 10 por mil. O valor vem da documentação local do SDK, na página de agentes gerenciados, que o descreve como preço de lista. Sem `webSearchMicros` na tabela, chamada com busca tem custo desconhecido. Modelo fora da tabela também. Nenhum dos dois casos vira zero.

## Configuração

| Propriedade | Padrão | Uso |
|---|---|---|
| `crew.llm.provider` | `simulated` | `anthropic` liga o modelo real |
| `crew.llm.api-key` | vazio | Sem ela, lê `ANTHROPIC_API_KEY`. Sem nenhuma, o provedor real falha no boot |
| `crew.llm.base-url` | vazio | Endereço alternativo da API |
| `crew.llm.model` | em `LlmProperties` | Modelo principal |
| `crew.llm.fallback-models` | em `LlmProperties` | Modelos para tentar após recusa. Vazio desliga |
| `crew.llm.max-tokens` | `64000` | Teto por resposta, incluindo o pensamento |
| `crew.llm.web-search-max-uses` | `8` | Buscas por chamada |
| `crew.llm.web-fetch-max-uses` | `8` | Páginas por chamada |
| `crew.llm.web-fetch-max-content-tokens` | `20000` | Texto por página |
| `crew.llm.max-attempts` | `3` | Tentativas por chamada |
| `crew.llm.retry-delay` | `1s` | Primeira espera, que dobra a cada tentativa |
| `crew.llm.timeout` | `15m` | Tempo total de uma resposta |
| `crew.llm.simulated-pause` | `1s` | Pausa por etapa no modo simulado |

Ao trocar o modelo principal, confira se o segundo modelo é aceito para ele e se os dois estão na tabela de preços.

## Modo simulado
Usa entregas fixas em português para os cinco agentes embutidos, com `[Simulação]` no título e aviso no resumo. O único FACT possível é um trecho literal devolvido por `searchKnowledge`. A decisão é sempre `NEEDS_EVIDENCE`. Agente fora dos cinco falha com mensagem clara.

## Como testar
`./mvnw verify -pl crew-web -am`

## Limites
- O modelo principal exige retenção de dados de 30 dias no provedor. Conta com retenção zero sem autorização recebe erro 400.
- O teto é conferido antes da chamada. Uma chamada pode ultrapassá-lo pelo próprio custo.
- Página em PDF é registrada sem texto. Citação dela aparece como fonte sem texto.
- A tentativa recusada antes de gerar texto entra no custo se vier na contagem de uso, mesmo que o provedor não a cobre. O gasto pode aparecer maior que o real.
- Buscas na web feitas por uma tentativa recusada só são contadas se o provedor as incluir no total da resposta.
