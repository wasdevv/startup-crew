# PR 08: Entrega

## O que muda
Imagem da aplicação, `compose.yaml`, CI, atualização de dependências, modelo de PR, scripts e README.

## Por quê
O projeto precisa subir em outra máquina com poucos comandos, e todo PR precisa provar os testes de banco e o caminho de acesso real, não só a compilação.

## Como funciona de ponta a ponta
1. `docker compose up --build --wait` constrói a imagem, sobe o Postgres com pgvector e espera o health da aplicação. O Flyway cria o schema no boot.
2. O CI roda dois trabalhos. `verify` usa um Postgres real e depois `scripts/check-integration-tests.sh`. `image` constrói a imagem, sobe o compose e roda `scripts/smoke.sh`.
3. O smoke confere health, desvio para o login, recusa de senha errada, acesso com a senha certa, abertura da tela inicial e recusa de envio sem token CSRF.

## Decisões
- **Modo simulado por padrão.** Ninguém gasta dinheiro só por subir o projeto. O modelo real exige duas escolhas: o provedor e a chave.
- **Senhas sem padrão.** O compose para com uma mensagem se faltar alguma no `.env`. Senha de exemplo acaba em produção.
- **Porta só em `127.0.0.1`, banco sem porta publicada.** Para expor na rede, ponha um proxy com HTTPS na frente e ligue `CREW_SECURE_COOKIE`.
- **Container restrito:** usuário 10001, raiz somente leitura, sem capabilities, `/tmp` em memória. `stop_grace_period` de 60s cobre os 30s que o worker pode levar para encerrar, com folga para as conexões web.
- **Healthcheck com `/dev/tcp` do bash**, porque a imagem JRE não garante `curl`.
- **Teste ignorado é falha.** O script parte das classes `*IT.java` do código e exige um relatório para cada uma, sem testes ignorados. Assim, classe que nem rodou também é pega. Só dois ignorados são aceitos, por nome: `OllamaEmbeddingLiveIT` e `LivePromptEvaluationIT`, que chamam modelos reais. Qualquer outro teste ignorado, unitário ou de banco, falha.
- **Testes fora do build da imagem**, porque dependem de banco. Eles rodam no trabalho `verify`.
- **Ollama em perfil opcional.** O `depends_on` com `required: false` só espera o download do modelo quando o perfil está ligado.

## Actions fixadas
O projeto usado como referência fixa actions por tag, não por SHA. Os SHAs vieram de workflows de outros repositórios clonados na máquina:

| Action | Versão anotada na origem | SHA |
|---|---|---|
| `actions/checkout` | v7.0.1 | `3d3c42e5aac5ba805825da76410c181273ba90b1` |
| `actions/setup-java` | v5 | `be666c2fcd27ec809703dec50e508c2fdc7f6654` |
| `actions/upload-artifact` | v7.0.2 | `cf430e030ddbb5b0abf93d22962f4752f3646cd9` |

A correspondência entre SHA e versão não foi conferida no GitHub.

## Como testar
```bash
cp .env.example .env
docker compose up -d --build --wait
set -a; . ./.env; set +a
scripts/smoke.sh
```

## Limites
- O build da imagem não foi executado localmente: exigiria baixar imagens. O primeiro teste real é o trabalho `image` do CI.
- As tags `pgvector/pgvector:0.8.1-pg17` e `eclipse-temurin:21` não foram consultadas no registro. As imagens são fixadas por tag, não por digest.
- O CI usa Postgres 17; o desenvolvimento local usou o 18.
- O smoke não executa um agente até a entrega.
- Não há publicação de imagem nem deploy.
