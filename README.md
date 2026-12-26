# Startup Crew

Equipe de agentes que valida uma ideia de startup: cada agente pesquisa, entrega um documento com fontes conferidas e espera a sua aprovação antes de alimentar o próximo.

![Painel de uma ideia, com os agentes e suas etapas](claude/docs/images/board-1440.png)

## Por que existe

Modelos de linguagem escrevem análises de mercado convincentes mesmo sem ter evidência. Aqui, a aplicação confere cada citação: a fonte precisa existir e o trecho citado precisa estar nela. Um fato sem citação verificada aparece como não comprovado. Você decide o que passa adiante, e cada ideia tem um teto de gasto.

Os agentes trabalham nesta ordem:

```mermaid
flowchart LR
    P[Investigador do problema] --> B[Conversas com compradores]
    P --> M[Tamanho do mercado]
    P --> R[Análise de concorrentes]
    P --> D[Seguir ou parar]
    B --> D
    M --> D
    R --> D
```

## Subir com Docker

1. Copie `.env.example` para `.env` e preencha `CREW_DB_PASSWORD`, `CREW_ADMIN_EMAIL` e `CREW_ADMIN_PASSWORD`. A senha de acesso precisa de 12 caracteres ou mais.
2. Rode `docker compose up -d --build --wait`.
3. Abra http://localhost:8090 e entre com o e-mail e a senha que você definiu.

A aplicação sobe em **modo simulado**: as entregas são de demonstração, não pesquisa real, e nada é cobrado.

O acesso é criado só na primeira subida: mudar `CREW_ADMIN_PASSWORD` depois não troca a senha de quem já existe. O mesmo vale para `CREW_DB_PASSWORD`, que o Postgres só lê ao criar o volume.

`docker compose down` para tudo e mantém os dados. Com `-v`, os dados são apagados.

## Subir sem Docker

Você precisa do Java 21 e de um Postgres com a extensão [pgvector](https://github.com/pgvector/pgvector) instalada.

1. Crie o banco: `createdb -h localhost -U postgres startup_crew`.
2. Defina o acesso:
   ```bash
   export CREW_DB_URL=jdbc:postgresql://localhost:5432/startup_crew
   export CREW_DB_USER=postgres CREW_DB_PASSWORD='senha do banco'
   export CREW_ADMIN_EMAIL=voce@example.com CREW_ADMIN_PASSWORD='12 caracteres ou mais'
   ```
3. Rode `scripts/run-local.sh` e abra http://localhost:8090.

A primeira subida cria as tabelas e a extensão `vector`. O usuário do banco precisa de permissão para criar a extensão, ou ela já deve existir. O script não lê o `.env`, que é só do Docker.

## Ligar o modelo real

> **Isto gasta dinheiro.** Cada execução é cobrada na sua conta da Anthropic, inclusive as que falham no meio.

Defina as duas variáveis, no `.env` ou no terminal, e suba de novo:

```bash
CREW_LLM_PROVIDER=anthropic
ANTHROPIC_API_KEY=sua-chave
```

- Só a chave não liga o modelo real. Com `anthropic` e sem chave, a aplicação não sobe e explica o motivo.
- O modelo padrão, `claude-opus-5-6`, exige que o provedor retenha os dados por 30 dias. Conta com retenção zero, sem autorização para esse modelo, tem a chamada recusada. `CREW_LLM_MODEL=claude-opus-5-5` não tem essa exigência. Em qualquer caso, não envie documentos que não possam sair da sua máquina.
- O teto de gasto da ideia é conferido antes de cada chamada. Com vários agentes ao mesmo tempo, o gasto pode passar do teto em até uma chamada por agente em andamento.

### Busca por significado com Ollama

Por padrão, a busca nos documentos usa um cálculo local simples, sem rede. Para usar um modelo de embeddings de verdade, também local:

```bash
make up-ollama
```

A primeira subida baixa o modelo `nomic-embed-text`. Para manter a escolha ao usar o `docker compose` direto, ponha `CREW_KNOWLEDGE_EMBEDDINGS=ollama` no `.env`. Depois da troca, documentos antigos só voltam a aparecer na busca quando forem reenviados.

## Configuração

### Acesso e servidor

| Variável | Padrão | Para que serve |
|---|---|---|
| `PORT` | `8090` | Porta da aplicação |
| `CREW_DB_URL`, `CREW_DB_USER`, `CREW_DB_PASSWORD` | ver `scripts/run-local.sh` | Banco. No Docker, só a senha é sua |
| `CREW_ADMIN_EMAIL`, `CREW_ADMIN_PASSWORD` | obrigatórias | Primeiro acesso |
| `CREW_SECURE_COOKIE` | `false` | Use `true` atrás de HTTPS |
| `CREW_FORWARD_HEADERS` | `none` | Tratamento dos cabeçalhos de proxy |
| `CREW_SESSION_TIMEOUT` | `8h` | Duração do acesso sem uso |
| `CREW_TIME_ZONE` | `America/Sao_Paulo` | Fuso das datas na tela |

### Propriedades `crew.*`

| Propriedade | Padrão | Para que serve |
|---|---|---|
| `crew.llm.provider` | `simulated` | `simulated` ou `anthropic` |
| `crew.llm.api-key` | vazio | Vazio, usa `ANTHROPIC_API_KEY` |
| `crew.llm.base-url` | vazio | Endereço alternativo da API |
| `crew.llm.model` | `claude-opus-5-6` | Modelo usado pelos agentes |
| `crew.llm.fallback-models` | `claude-opus-5-5` | Modelos alternativos, separados por vírgula |
| `crew.llm.max-tokens` | `64000` | Limite de saída por chamada |
| `crew.llm.web-search-max-uses` | `8` | Limite de buscas na web |
| `crew.llm.web-fetch-max-uses` | `8` | Limite de páginas abertas |
| `crew.llm.web-fetch-max-content-tokens` | `20000` | Tamanho máximo de cada página lida |
| `crew.llm.max-attempts` | `3` | Tentativas por chamada |
| `crew.llm.retry-delay` | `1s` | Espera entre tentativas |
| `crew.llm.timeout` | `15m` | Tempo máximo de uma chamada |
| `crew.llm.simulated-pause` | `1s` | Pausa do modo simulado |
| `crew.knowledge.embeddings` | `hashing` | `hashing` ou `ollama` |
| `crew.knowledge.ollama-url` | `http://127.0.0.1:11434` | Endereço do Ollama |
| `crew.knowledge.ollama-model` | `nomic-embed-text` | Precisa gerar 768 dimensões |
| `crew.knowledge.ollama-timeout` | `60s` | Tempo máximo por chamada |
| `crew.knowledge.max-file-size` | `10MB` | Tamanho máximo por arquivo |
| `crew.knowledge.max-pages` | `300` | Páginas por documento |
| `crew.knowledge.max-chunks` | `1000` | Trechos por documento |
| `crew.knowledge.chunk-size` | `1200` | Tamanho de cada trecho |
| `crew.knowledge.chunk-overlap` | `200` | Parte repetida entre trechos vizinhos |
| `crew.knowledge.search-limit` | `8` | Trechos devolvidos por busca |
| `crew.knowledge.min-similarity` | vazio | Semelhança mínima. Vazio, usa o valor de cada modelo |
| `crew.knowledge.min-term-coverage` | `0.6` | Parte mínima das palavras da busca que o trecho precisa ter |
| `crew.worker.enabled` | `true` | Liga o processamento da fila |
| `crew.worker.concurrency` | `4` | Agentes ao mesmo tempo |
| `crew.worker.poll-interval` | `2s` | Intervalo de consulta da fila |
| `crew.worker.lease` | `2m` | Prazo até outra instância assumir a execução |
| `crew.worker.recovery-interval` | `30s` | Intervalo da busca por execuções abandonadas |
| `crew.worker.shutdown-grace` | `25s` | Espera pelas execuções ao desligar |
| `crew.worker.max-backoff` | `30s` | Espera máxima após erros seguidos |
| `crew.prompts.directory` | vazio | Pasta que substitui o catálogo de agentes embutido |
| `crew.admin.email`, `crew.admin.password` | obrigatórias | Use `CREW_ADMIN_EMAIL` e `CREW_ADMIN_PASSWORD` |
| `crew.web.time-zone` | `America/Sao_Paulo` | Use `CREW_TIME_ZONE` |
| `crew.web.login.max-per-account` | `5` | Tentativas de acesso por conta na janela |
| `crew.web.login.max-per-address` | `30` | Tentativas por endereço na janela |
| `crew.web.login.window` | `15m` | Janela do bloqueio de acesso |
| `crew.web.login.max-tracked` | `10000` | Máximo de contas e endereços acompanhados |
| `crew.web.stream.max-connections` | `200` | Conexões ao vivo no total |
| `crew.web.stream.max-per-user` | `8` | Conexões ao vivo por pessoa |
| `crew.web.stream.heartbeat` | `15s` | Sinal para manter a conexão aberta |
| `crew.web.stream.lifetime` | `15m` | Duração máxima de cada conexão |

Toda propriedade pode vir de variável de ambiente: `crew.worker.poll-interval` vira `CREW_WORKER_POLLINTERVAL`. No Docker, só chegam à aplicação as variáveis listadas em `compose.yaml`; acrescente as outras em `environment`.

## Arquitetura

```mermaid
flowchart TD
    web[crew-web<br>telas, SSE, segurança] --> app[crew-application<br>casos de uso e portas]
    web --> infra[crew-infrastructure<br>adaptadores e fila]
    infra --> app
    app --> domain[crew-domain<br>regras, só JDK]
    infra --> pg[(Postgres + pgvector<br>dados, fila e busca)]
    infra -. só com anthropic .-> llm[API da Anthropic]
    infra -. só com ollama .-> ollama[Ollama]
```

A fila de execuções fica no próprio Postgres. Um worker pega a execução, monta o prompt, chama o modelo e confere as citações. A entrega então espera a sua revisão. Se você aprovar, ela entra na base de conhecimento e libera os agentes que dependem dela. Se pedir mudanças, nasce uma nova revisão com o seu comentário.

Detalhes em [arquitetura](claude/docs/architecture.md) e [convenções](claude/docs/conventions.md). Cada etapa tem uma página em [claude/docs/prs](claude/docs/prs).

## Desenvolvimento

```bash
CREW_TEST_JDBC_URL=jdbc:postgresql://localhost:5432/crew_test CREW_TEST_DB_PASSWORD='senha do banco' ./mvnw verify
scripts/check-integration-tests.sh
```

Use um banco só para testes: eles apagam o schema. Sem `CREW_TEST_JDBC_URL`, os testes de banco são ignorados, e o segundo comando acusa isso. Ele só aceita dois ignorados, os que chamam um modelo de verdade: `OllamaEmbeddingLiveIT` (liga com `CREW_OLLAMA_URL`) e `LivePromptEvaluationIT` (liga com `CREW_EVAL_LIVE=true`). `make help` lista os atalhos.

## Limites conhecidos

- Citação verificada prova que o trecho está na fonte. Não prova que a fonte está certa nem que a conclusão decorre dela.
- O modo simulado mostra o fluxo, não a qualidade da pesquisa.
- Sem preço cadastrado para o modelo, a execução para, em vez de assumir custo zero.
- Upload de até 10 MB e 300 páginas por arquivo.
- A porta só abre em `127.0.0.1` no Docker. Para expor na rede, ponha um proxy com HTTPS na frente.
- Não há backup automático do banco.
