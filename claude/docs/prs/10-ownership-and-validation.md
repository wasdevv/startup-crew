# PR 10: Posse dos recursos e validação do que é digitado

## O que muda
Dois testes de integração sobem a aplicação inteira com Postgres real. `ResourceOwnershipIT` confere que cada pessoa só vê e altera o que é dela. `TypedInputIT` confere o que cada campo aceita e como responde ao que não aceita. Dois defeitos no envio de arquivo, achados por eles, foram corrigidos.

## Por quê
Os testes de tela usam serviços falsos, então não provam que o SQL filtra por dono. Eles também não passam pelo Tomcat, que lê o formulário antes da aplicação. Os dois defeitos estavam ali.

## Defeitos corrigidos
| Situação | Antes | Agora |
|---|---|---|
| Nome de arquivo com U+0000 | Erro 500 | Erro 400 com uma página em português que pede para trocar o nome |
| Nome longo, por exemplo 255 letras acentuadas | "O arquivo passa do limite de 10 MB", mesmo com arquivo pequeno | Arquivo aceito, com o nome encurtado para 120 caracteres |

O Tomcat recusa U+0000 no nome durante a leitura do formulário, no filtro de CSRF, antes de qualquer controller. `UnreadableFileNameFilter` fica logo antes dele e responde 400. O segundo caso vinha do limite de 512 bytes do Tomcat para o cabeçalho de cada parte do formulário. `server.tomcat.max-part-header-size` passou para 8 KB.

## Como funciona
**Posse.** O teste cria duas startups de uma conta e uma de outra, cada uma com execução, documento e chamada ao modelo. Para cada rota com id, tenta todas as combinações de pessoa, startup e item que não são válidas. Isso inclui a execução de outra startup da mesma conta. Cada tentativa precisa responder 404 e deixar as tabelas de negócio iguais. Depois, a mesma rota é chamada por quem é dono e precisa funcionar, para o 404 não vir de um pedido malfeito.

**Rota nova.** O teste compara as rotas do `RequestMappingHandlerMapping` com duas listas: rotas que recebem id e rotas que não recebem. Qualquer rota fora delas quebra o teste. Uma rota com variável no caminho não pode entrar na segunda lista.

**Validação.** O teste entra pelo login e envia formulários por HTTP.

| Entrada | Resposta |
|---|---|
| Acentos e emoji, até o limite exato | Salvos sem alteração |
| Campo obrigatório vazio, só com espaços ou só com U+0000 | 422 com a mensagem do campo |
| Campo opcional vazio | Salvo vazio |
| Texto acima do limite | 422 com o limite na mensagem, e o texto continua na tela |
| U+0000 no meio do texto | Removido, e o resto é salvo |
| Teto de gasto que não é um valor válido | 422 com a mensagem do teto |
| Custo informado que não é um valor válido | A tela volta com a mensagem do campo, e a chamada continua sem custo |
| E-mail ou senha com qualquer desses valores | "E-mail ou senha incorretos." |

## Decisões
- **U+0000 em texto é removido, não recusado.** Já era assim em `TypedText`. O caractere é invisível, e a pessoa não teria o que corrigir. No nome do arquivo é recusado porque o Tomcat interrompe a leitura do formulário.
- **Nome de arquivo longo é encurtado, não recusado.** Também já era assim, em `UploadPolicy`.
- **O executor de agentes fica desligado nos testes.** Assim nenhuma execução muda de estado durante a comparação.

## Como testar
```bash
CREW_TEST_JDBC_URL=jdbc:postgresql://localhost:55433/crew_test ./mvnw verify
```

O banco indicado é apagado e recriado.

## Limites
- O teste de rotas obriga a classificar uma rota nova. Se alguém puser na lista sem id uma rota que recebe o id por parâmetro ou corpo, ele não percebe.
- O limite conta unidades UTF-16, como o `maxlength` do navegador. Um emoji conta como dois ou mais.
- Emoji composto, como 👩‍🚀, perde o caractere de junção no nome do arquivo e aparece como dois.
- Cabeçalho de arquivo acima de 8 KB ainda recebe a mensagem de limite de 10 MB.
