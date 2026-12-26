# PR 07: Telas e acompanhamento ao vivo

## O que muda
Entrega a aplicação que a pessoa usa: login, lista de ventures, painel com a trilha dos agentes, detalhe da execução, documentos, configurações e catálogo de agentes. O painel e a execução se atualizam sozinhos.

## Por quê
Os agentes só avançam com aprovação humana. A tela precisa mostrar o que espera decisão, quanto já custou e quais fatos não têm prova.

## Como funciona
1. No boot, `AdminBootstrap` cria a primeira conta com `CREW_ADMIN_EMAIL` e `CREW_ADMIN_PASSWORD`. Sem elas a aplicação não sobe. Se a conta já existe, nada muda: trocar a variável não troca a senha.
2. O controller chama um serviço da aplicação passando o id de quem está logado e entrega à tela um modelo pronto (`BoardView`, `RunView`). Nenhum template dispara consulta.
3. A página abre `/ventures/{id}/events`. A conexão assina os eventos, avisa que está pronta e só então lê o que faltava.
4. A cada aviso, `app.js` busca o fragmento da tela e troca apenas os blocos `data-live` que mudaram.
5. Sem JavaScript, todos os formulários funcionam e a pessoa recarrega a página para ver novidades.

## Decisões
- **Evento é sinal, não conteúdo.** O SSE leva só o id da execução e o tipo. O estado vem sempre do servidor, já escapado.
- **Retomada.** O aviso do assinante só acorda a conexão, que lê `RunEvents.after` a partir do último enviado. A leitura é ordenada, então nada se perde nem se repete, mesmo com avisos trocados. `Last-Event-ID` e `?after=` valem como ponto de partida.
- **Limites.** São 200 conexões no total e 8 por conta. A nona aba encerra a mais antiga em vez de ser recusada, porque um navegador que fechou só é percebido no próximo ping (15 s). Aba escondida se desconecta. Cada conexão dura no máximo 15 minutos e o navegador reabre.
- **Texto em digitação.** Um bloco com texto digitado nunca é substituído. Se a execução mudou de estado, aparece um aviso ao lado do texto.
- **Texto do modelo.** Tudo sai por `th:text`. As duas exceções passam por `SafeMarkdown`, que escapa o HTML antes de aplicar um subconjunto pequeno. Links de fonte aceitam só http e https.
- **CSP sem `unsafe-inline`.** Não há estilo nem script na página. Larguras e posições são atributos SVG.
- **Limite de login.** A tentativa é contada antes de conferir a senha, para requisições paralelas não passarem do limite. São 5 por conta e endereço e 30 por endereço, em 15 minutos, em memória com tamanho máximo.
- **Upload acima do limite.** O Tomcat descarta o formulário inteiro, inclusive o token CSRF. `RefusedRequestHandler` reconhece esse caso e mostra a mensagem de tamanho em vez de um 403.
- **Trilha.** `TrackLayout` calcula o mapa no servidor. Ligações já implicadas por outras não são desenhadas, mas a lista mostra todas as aprovações que faltam. Uma ligação longa desvia das estações do caminho.
- **Custo.** Gasto com chamada sem preço aparece como "ao menos" ou "custo desconhecido", nunca como zero. Os valores são em dólares.
- **Fonte.** Fira Sans servida pela própria aplicação, com a licença OFL ao lado.

## Configuração
| Variável | Padrão |
|---|---|
| `CREW_DB_URL`, `CREW_DB_USER`, `CREW_DB_PASSWORD` | `jdbc:postgresql://localhost:5432/startup_crew`, `startup_crew`, vazio |
| `CREW_ADMIN_EMAIL`, `CREW_ADMIN_PASSWORD` | obrigatórias; senha de 12 caracteres a 72 bytes |
| `PORT` | `8090` |
| `CREW_SECURE_COOKIE` | `false`; use `true` atrás de HTTPS |
| `CREW_FORWARD_HEADERS` | `none`; use `native` atrás de um proxy confiável |
| `CREW_SESSION_TIMEOUT`, `CREW_TIME_ZONE` | `8h`, `America/Sao_Paulo` |

`crew.web.login.*` e `crew.web.stream.*` ajustam os limites.

## Como testar
`./mvnw verify`. Os testes de tela usam serviços falsos em `src/test`. `EventStreamTest` sobe um servidor de verdade.

Para ver as telas com dados de exemplo, rode `PreviewApplication`, em `src/test`, pela IDE. O login está nas constantes da classe.

![Painel](../images/board-1440.png)
![Execução](../images/run-1440.png)

As demais capturas, em 1440 e 390 pixels, estão na pasta `images` ao lado.

## Limites
- Contadores de login e conexões ficam na memória de uma instância.
- Atrás de proxy sem `CREW_FORWARD_HEADERS`, todas as pessoas parecem vir do mesmo endereço e dividem o limite de 30 tentativas.
- Uma conexão ao vivo já aberta sobrevive ao logout por até 15 minutos, sem levar conteúdo.
- Não há tela para criar outras contas nem para trocar a senha.
- A primeira conexão não relê o passado: a página busca o estado atual ao conectar.
