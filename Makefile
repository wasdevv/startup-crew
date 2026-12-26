.PHONY: help verify run up up-ollama down logs smoke

help:
	@echo "make verify     testes e verificação completa"
	@echo "make run        aplicação com o Postgres local"
	@echo "make up         aplicação e Postgres em containers"
	@echo "make up-ollama  o mesmo, com embeddings do Ollama"
	@echo "make down       para os containers e mantém os dados"
	@echo "make logs       acompanha o log da aplicação"
	@echo "make smoke      confere uma instância que já está no ar"

verify:
	./mvnw -B verify

run:
	scripts/run-local.sh

up:
	docker compose up -d --build --wait

up-ollama:
	CREW_KNOWLEDGE_EMBEDDINGS=ollama docker compose --profile ollama up -d --build

down:
	docker compose --profile ollama down

logs:
	docker compose logs -f app

smoke:
	scripts/smoke.sh
