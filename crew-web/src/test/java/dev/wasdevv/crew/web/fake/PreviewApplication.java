package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.UserAccount;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.domain.venture.Venture;
import dev.wasdevv.crew.web.config.SecurityConfig;
import dev.wasdevv.crew.web.config.WebConfig;
import dev.wasdevv.crew.web.controller.VentureController;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

@EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class})
@Import({WebConfig.class, SecurityConfig.class, FakeServices.class})
@ComponentScan(basePackageClasses = VentureController.class)
public final class PreviewApplication {

    public static final String EMAIL = "fundador@exemplo.test";
    public static final String PASSWORD = "senha-de-demonstracao";
    private static final String PITCH =
            "Clínicas veterinárias pequenas perdem horários porque o tutor falta sem avisar. Um assistente confirma, remarca e preenche a vaga por mensagem.";

    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(PreviewApplication.class,
                "--crew.admin.email=" + EMAIL, "--crew.admin.password=" + PASSWORD);
        UUID owner = context.getBean(FakeUsers.class).findByEmail(EMAIL).map(UserAccount::id).orElseThrow();
        FakeVentures ventures = context.getBean(FakeVentures.class);
        FakeCrew crew = context.getBean(FakeCrew.class);
        FakeRunEvents events = context.getBean(FakeRunEvents.class);

        Venture agenda = add(ventures, owner, "Agenda sem faltas", PITCH, 2, 1, 1_870_000);
        crew.approved(crew.queue(agenda.id(), "problem-scout", ""), new Money(640_000), Samples.market(), Samples.sources());
        AgentRun first = crew.submit(crew.queue(agenda.id(), "market-size", ""), new Money(510_000), Samples.market(), Samples.sources());
        AgentRun second = crew.requestChanges(agenda.id(), first.id(), owner, "Separe as clínicas por porte e diga de onde saiu cada número.");
        crew.submit(second, new Money(480_000), Samples.market(), Samples.sources());
        AgentRun working = crew.work(crew.queue(agenda.id(), "buyer-calls", ""));
        events.publish(agenda.id(), working.id(), RunEvent.Type.TOOL_CALLED, "Busca nos documentos: motivo das faltas");
        crew.fail(crew.queue(agenda.id(), "rival-check", ""), StopReason.PROVIDER_ERROR, "O provedor ficou fora do ar por mais de um minuto.", new Money(240_000));
        FakeKnowledge knowledge = context.getBean(FakeKnowledge.class);
        knowledge.add(agenda.id(), null, DocumentOrigin.UPLOAD, "entrevistas-novembro.md");
        knowledge.add(agenda.id(), first.id(), DocumentOrigin.DELIVERABLE, "Investigador do problema: clínicas perdem horário");

        Venture stopped = add(ventures, owner, "Estoque de peças usadas", "Oficinas compram peças usadas por telefone, sem saber o que existe perto. Um catálogo compartilhado mostra o estoque de desmanches legalizados.", 1, 0, 5_020_000);
        AgentRun scout = crew.approved(crew.queue(stopped.id(), "problem-scout", ""), new Money(3_120_000), Samples.market(), Samples.sources());
        context.getBean(FakeCosts.class).addUnknown(scout);
        AgentRun buyers = crew.approved(crew.queue(stopped.id(), "buyer-calls", ""), new Money(1_100_000), Samples.market(), Samples.sources());
        crew.markOutdated(buyers.id());
        crew.fail(crew.queue(stopped.id(), "market-size", ""), StopReason.BUDGET_EXHAUSTED, "Gasto de US$ 5,02 para um teto de US$ 5,00.", new Money(800_000));

        Venture cut = add(ventures, owner, "Aluguel de ferramentas", "Vizinhos alugam furadeira, serra e escada por dia.", 0, 0, 310_000);
        FakeCosts costs = context.getBean(FakeCosts.class);
        AgentRun lost = crew.fail(crew.queue(cut.id(), "problem-scout", ""), StopReason.PROVIDER_ERROR, "", new Money(310_000));
        costs.report(cut.id(), owner, costs.addUnknown(lost), new Money(12_300));
        costs.addUnknown(lost);

        Venture done = add(ventures, owner, "Marmita por assinatura", "Escritórios pequenos querem almoço previsível sem refeitório.", 5, 0, 2_300_000);
        for (String agent : List.of("problem-scout", "buyer-calls", "market-size", "rival-check")) {
            crew.approved(crew.queue(done.id(), agent, ""), new Money(460_000), Samples.market(), Samples.sources());
        }
        crew.submit(crew.queue(done.id(), "go-or-no-go", ""), new Money(460_000), Samples.decision(), List.of());
        add(ventures, owner, "Reforço escolar em grupo", "Pais dividem um professor particular entre três ou quatro alunos da mesma rua.", 0, 0, 0);
        System.out.println("PREVIEW " + agenda.id() + " " + stopped.id() + " " + done.id() + " " + cut.id() + " " + ventures.all().getLast().id());
    }

    private static Venture add(
            FakeVentures ventures, UUID owner, String name, String pitch, int approved, int active, long spent) {
        return ventures.add(new VentureOverview(
                new Venture(UUID.randomUUID(), owner, name, pitch, "Brasil", Money.ofCents(500), "", Instant.now()),
                approved, active, new Money(spent), spent > 5_000_000, false));
    }
}
