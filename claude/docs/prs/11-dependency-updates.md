# PR 11: Atualizações automáticas mais contidas

## O que muda
- O Dependabot passa de semanal para mensal, com menos PRs abertos ao mesmo tempo.
- Versões maiores de bibliotecas e imagens deixam de abrir PR sozinhas.
- O SDK do provedor do modelo sai da automação.

## Por quê
A primeira execução abriu nove PRs de uma vez, com saltos grandes como Spring Boot 4 e Java 25. Esses saltos pedem decisão e teste, e não um clique. O SDK do modelo muda o formato das mensagens e o cálculo de custo, então a atualização é feita à mão, junto com os testes do adaptador.

## Como testar
Depois do merge, a aba de dependências do repositório mostra a configuração lida sem erro.

## Limites
Uma versão maior com correção de segurança precisa ser acompanhada pelos alertas do repositório.
