# Convenções

- Código, nomes, chaves e variáveis de ambiente em inglês. Texto que a pessoa lê, em português.
- Nenhum comentário ou Javadoc no código, incluindo SQL, YAML, HTML, CSS e JS. O porquê fica em `claude/docs/`.
- Dependências apontam para dentro. Porta nova nasce em `application.port`.
- Classes `final` ou records, injeção pelo construtor, sem estado estático mutável, sem Lombok.
- SQL explícito com `JdbcClient`. Nenhuma consulta dentro de laço: lista usa `JOIN`, agregação ou `= ANY(:ids)`, e escrita em lote usa batch.
- Toda listagem sensível a volume tem teste que conta as consultas e prova que o número não cresce com as linhas.
- Testes unitários com fakes escritos à mão. Teste que depende de banco termina em `IT` e usa Postgres real, sem mock.
- Nenhum teste chama rede externa.
- Erro de regra é `DomainException` com `code` estável. Recurso inexistente ou de outra pessoa é `NotFoundException`.
- PR pequeno, com um assunto só e uma página em `claude/docs/prs/NN-assunto.md`: o que muda, por quê, como funciona de ponta a ponta, decisões, como testar e limites conhecidos.

## Testes de integração

```bash
CREW_TEST_JDBC_URL=jdbc:postgresql://localhost:55433/crew_test ./mvnw verify
```

`CREW_TEST_DB_USER` tem padrão `postgres` e `CREW_TEST_DB_PASSWORD` é vazio por padrão. Sem a URL, os testes `IT` aparecem como ignorados, e isso não conta como verde.
