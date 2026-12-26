# PR 01: Fundação

## O que muda
Cria os quatro módulos, o domínio, as portas da aplicação, o schema inicial e o teste de arquitetura.

## Por quê
As próximas partes são feitas em paralelo. Um contrato que compila evita que cada uma invente o seu.

## Decisões
- Módulos Maven em vez de só pacotes: a dependência invertida não compila.
- `AgentRun` é imutável e valida as próprias transições. O repositório confirma o estado esperado ao gravar, o que resolve cliques simultâneos.
- `AgentModel` esconde o laço de ferramentas inteiro. O formato das mensagens é do provedor e não vaza para a aplicação.
- Uma só forma de entrega para todos os agentes. Agente novo é configuração.
- Vetores de 768 dimensões, com o nome do modelo em cada trecho, para nunca comparar embeddings de modelos diferentes.

## Como testar
`./mvnw verify`

## Limites
Ainda não há aplicação para abrir: esta etapa só entrega contratos e regras.
