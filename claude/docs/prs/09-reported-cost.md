# PR 09: Custo informado

## O que muda
Quando uma chamada ao modelo fica com custo desconhecido, o painel e as configurações listam essa chamada com agente, revisão, horário e modelo. A pessoa digita o valor em US$ que viu no painel do provedor, e a startup volta a funcionar.

Em um commit separado, a interface passa a dizer "startup" no lugar de "venture". As rotas não mudam.

## Por quê
Uma queda de conexão no meio da resposta deixa a chamada sem custo. O sistema bloqueia a startup nesse caso, porque não consegue conferir o teto. Sem uma forma de informar o valor, o bloqueio não terminava nunca.

## Como funciona
1. `CostService.uncosted` lista as chamadas sem custo medido, com as pendentes primeiro.
2. A pessoa envia o valor em `POST /ventures/{id}/calls/{callId}/cost`.
3. `CostService.report` trava a startup, confere dono, chamada e limite, grava valor, autor e horário e publica `COST_REPORTED`.
4. O gasto passa a somar o custo medido ou, na falta dele, o informado. A startup só destrava quando nenhuma chamada está pendente.
5. O teto continua valendo. Se o valor informado o atinge, a tela pede para aumentar o teto.

## Decisões
- **O desconhecido não é apagado.** `cost_micros` continua nulo, e o valor digitado vai para `reported_cost_micros`, com `reported_by` e `reported_at`. O banco recusa informe sem autor ou sem data, e recusa informe sobre um custo medido.
- **O sistema não sugere valor.** O campo nasce vazio, e enviar vazio é erro. Zero só entra se a pessoa digitar zero.
- **O primeiro valor vence.** A gravação só acontece se ainda não há informe. O segundo envio recebe um aviso.
- **Vírgula ou ponto.** Os dois separam decimais, com até 6 casas. `1.234` é recusado, porque pode ser mil ou um dólar e pouco, e a tela pede a vírgula.
- **Limite de US$ 1.000 por chamada.** Serve para pegar erro de digitação.
- **Medido e informado aparecem separados.** Todo gasto que inclui valor digitado diz isso, e as configurações guardam o histórico.
- **`reported_by` é conferido no fim da transação.** Assim a exclusão da conta, que apaga as chamadas em cascata, não esbarra na referência ao autor.

## Como testar
```
CREW_TEST_JDBC_URL=jdbc:postgresql://localhost:55433/crew_test ./mvnw verify
```
- `DefaultCostServiceTest`: desbloqueio, teto, zero digitado, limite e dono.
- `ReportedCostIT`: somas, envios simultâneos, regras do banco e número de consultas.
- `CostScreenTest` e `CostInputTest`: telas, formulário e leitura do valor.

## Limites
- Um valor digitado errado não pode ser corrigido pela tela. O formulário avisa antes do envio.
- A lista mostra até 100 chamadas. As pendentes vêm primeiro, então as demais aparecem conforme as primeiras são resolvidas.
- O sistema não confere o valor com o provedor.
- Uma execução que já parou não recomeça sozinha. A pessoa inicia de novo.
