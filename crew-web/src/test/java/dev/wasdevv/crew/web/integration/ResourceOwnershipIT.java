package dev.wasdevv.crew.web.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import dev.wasdevv.crew.web.StartupCrewApplication;
import dev.wasdevv.crew.web.fake.Samples;
import dev.wasdevv.crew.web.security.CrewUser;
import java.nio.charset.StandardCharsets;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.UriComponentsBuilder;

@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ResourceOwnershipIT extends RunningApplication {

    private static final String VENTURE = "/ventures/{id}";
    private static final String RUN = VENTURE + "/runs/{runId}";

    private static final Set<String> ROUTES_WITHOUT_RESOURCE = Set.of(
            "GET /", "GET /login", "GET /agents", "GET /ventures", "GET /ventures/new", "POST /ventures");

    private static final List<Route> ROUTES_WITH_RESOURCE = List.of(
            Route.get(VENTURE),
            Route.get(VENTURE + "/board"),
            Route.get(VENTURE + "/events"),
            Route.get(VENTURE + "/settings"),
            Route.get(VENTURE + "/documents"),
            Route.get(RUN),
            Route.get(RUN + "/live"),
            Route.post(VENTURE + "/settings", "AWAITING_REVIEW", Map.of("budget", "9,00")),
            Route.post(VENTURE + "/documents", "AWAITING_REVIEW", Map.of()),
            Route.post(VENTURE + "/documents/{documentId}/delete", "AWAITING_REVIEW", Map.of()),
            Route.post(VENTURE + "/agents/{agentId}/start", "FAILED", Map.of()),
            Route.post(VENTURE + "/start-ready", "FAILED", Map.of()),
            Route.post(VENTURE + "/calls/{callId}/cost", "FAILED", Map.of("value", "0,25")),
            Route.post(RUN + "/approve", "AWAITING_REVIEW", Map.of()),
            Route.post(RUN + "/changes", "AWAITING_REVIEW", Map.of("feedback", "Detalhe o preço")),
            Route.post(RUN + "/cancel", "QUEUED", Map.of()));

    @Autowired
    private MockMvc mvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Autowired
    private KnowledgeService knowledge;

    @Autowired
    private DeliverableRepository deliverables;

    private TestDatabase database;
    private UUID owner;
    private UUID stranger;

    @BeforeEach
    void startWithTwoAccounts() {
        database = TestDatabase.clean();
        owner = database.seedUser();
        stranger = database.seedUser();
    }

    static List<Route> routesWithResource() {
        return ROUTES_WITH_RESOURCE;
    }

    @Test
    void everyRouteOfTheApplicationIsClassified() {
        Set<String> classified = new TreeSet<>(ROUTES_WITHOUT_RESOURCE);
        ROUTES_WITH_RESOURCE.forEach(route -> classified.add(route.toString()));

        Set<String> served = new TreeSet<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (handler.getBeanType().getName().startsWith(StartupCrewApplication.class.getPackageName())) {
                served.addAll(routes(info));
            }
        });

        assertThat(served)
                .as("rota nova entra em ROUTES_WITH_RESOURCE se recebe id, ou em ROUTES_WITHOUT_RESOURCE")
                .isEqualTo(classified);
        assertThat(ROUTES_WITHOUT_RESOURCE).noneMatch(route -> route.contains("{"));
    }

    @ParameterizedTest
    @MethodSource("routesWithResource")
    void refusesEveryCombinationThatIsNotOfThePersonAsking(Route route) throws Exception {
        List<Resources> all = List.of(
                seed(owner, route), seed(owner, route), seed(stranger, route));
        Map<String, String> before = snapshot();

        for (UUID person : List.of(owner, stranger)) {
            for (Resources target : all) {
                for (Resources child : route.hasChild() ? all : List.of(target)) {
                    if (target.owner().equals(person) && child.equals(target)) {
                        continue;
                    }
                    String attempt = "%s, dono=%s, item da mesma venture=%s"
                            .formatted(route, target.owner().equals(person), child.equals(target));
                    MvcResult result = perform(route, person, target, child);
                    assertThat(result.getResponse().getStatus()).as(attempt).isEqualTo(404);
                    assertThat(result.getResponse().getContentAsString())
                            .as(attempt)
                            .contains("Ela não existe ou não pertence à sua conta.");
                    assertThat(snapshot()).as(attempt).isEqualTo(before);
                }
            }
        }
    }

    @ParameterizedTest
    @MethodSource("routesWithResource")
    void servesTheOwnerAndTouchesOnlyTheirVenture(Route route) throws Exception {
        Resources target = seed(owner, route);
        Resources sibling = seed(owner, route);
        Resources foreign = seed(stranger, route);
        String targetBefore = contents(target);
        String siblingBefore = contents(sibling);
        String foreignBefore = contents(foreign);

        MvcResult result = perform(route, owner, target, target);

        assertThat(result.getResponse().getStatus()).isEqualTo(route.writes() ? 302 : 200);
        assertThat(contents(target).equals(targetBefore)).as("altera a própria venture").isEqualTo(!route.writes());
        assertThat(contents(sibling)).isEqualTo(siblingBefore);
        assertThat(contents(foreign)).isEqualTo(foreignBefore);
    }

    @Test
    void listShowsOnlyOwnVentures() throws Exception {
        Resources own = seed(owner, Route.get(VENTURE));
        Resources foreign = seed(stranger, Route.get(VENTURE));

        String html = mvc.perform(MockMvcRequestBuilders.get("/ventures").with(user(account(owner))))
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains(own.venture().toString()).doesNotContain(foreign.venture().toString());
    }

    private MvcResult perform(Route route, UUID person, Resources target, Resources child) throws Exception {
        String path = UriComponentsBuilder.fromPath(route.pattern())
                .buildAndExpand(Map.of(
                        "id", target.venture(),
                        "runId", child.run(),
                        "documentId", child.document(),
                        "callId", child.call(),
                        "agentId", "problem-scout"))
                .toUriString();
        AbstractMockHttpServletRequestBuilder<?> request = route.uploads()
                ? MockMvcRequestBuilders.multipart(path).file(new MockMultipartFile(
                        "file", "novo.txt", "text/plain", "Outra entrevista".getBytes(StandardCharsets.UTF_8)))
                : MockMvcRequestBuilders.request(route.method(), path);
        route.form().forEach(request::param);
        return mvc.perform(request.with(user(account(person))).with(csrf())).andReturn();
    }

    private Resources seed(UUID person, Route route) {
        String runStatus = route.runStatus();
        UUID venture = database.seedVenture(person);
        UUID run = database.seedRun(venture, "problem-scout", 1, runStatus);
        if (runStatus.equals("AWAITING_REVIEW")) {
            deliverables.save(run, Samples.market());
        }
        UUID document = knowledge.upload(
                        venture, person, "entrevista.txt", "Falta sem aviso".getBytes(StandardCharsets.UTF_8))
                .id();
        return new Resources(person, venture, run, document, seedCall(venture, run, route.reportsCost() ? null : 1_000L));
    }

    private long seedCall(UUID venture, UUID run, Long costMicros) {
        return database.jdbc()
                .sql("""
                        INSERT INTO llm_calls (
                            venture_id, run_id, model, input_tokens, output_tokens, cache_read_tokens,
                            cache_write_tokens, web_searches, cost_micros, stop_reason, created_at)
                        VALUES (:venture, :run, 'simulated', 10, 10, 0, 0, 0, :cost, 'end_turn', now())
                        RETURNING id
                        """)
                .param("venture", venture)
                .param("run", run)
                .param("cost", costMicros, Types.BIGINT)
                .query(Long.class)
                .single();
    }

    private Map<String, String> snapshot() {
        Map<String, String> state = new TreeMap<>();
        for (String table : List.of(
                "ventures", "agent_runs", "run_inputs", "deliverables", "sources", "run_events", "llm_calls",
                "documents", "document_chunks")) {
            state.put(table, rows("SELECT * FROM " + table, Map.of()));
        }
        return state;
    }

    private String contents(Resources resources) {
        return Stream.of(
                        "SELECT * FROM ventures WHERE id = :venture",
                        "SELECT * FROM agent_runs WHERE venture_id = :venture",
                        "SELECT * FROM run_events WHERE venture_id = :venture",
                        "SELECT * FROM documents WHERE venture_id = :venture",
                        "SELECT * FROM llm_calls WHERE venture_id = :venture")
                .map(query -> rows(query, Map.of("venture", resources.venture())))
                .toList()
                .toString();
    }

    private String rows(String query, Map<String, ?> parameters) {
        return database.jdbc()
                .sql("SELECT coalesce(string_agg(r::text, chr(10) ORDER BY r::text), '') FROM (" + query + ") r")
                .params(parameters)
                .query(String.class)
                .single();
    }

    private static CrewUser account(UUID id) {
        return new CrewUser(id, id + "@example.test", "hash");
    }

    private static Set<String> routes(RequestMappingInfo info) {
        Set<String> routes = new TreeSet<>();
        for (String pattern : info.getPatternValues()) {
            if (info.getMethodsCondition().isEmpty()) {
                routes.add("ANY " + pattern);
            }
            info.getMethodsCondition().getMethods().forEach(method -> routes.add(method + " " + pattern));
        }
        return routes;
    }

    private record Resources(UUID owner, UUID venture, UUID run, UUID document, long call) {}

    record Route(HttpMethod method, String pattern, String runStatus, Map<String, String> form) {

        static Route get(String pattern) {
            return new Route(HttpMethod.GET, pattern, "AWAITING_REVIEW", Map.of());
        }

        static Route post(String pattern, String runStatus, Map<String, String> form) {
            return new Route(HttpMethod.POST, pattern, runStatus, form);
        }

        boolean writes() {
            return method.equals(HttpMethod.POST);
        }

        boolean uploads() {
            return writes() && pattern.endsWith("/documents");
        }

        boolean reportsCost() {
            return pattern.contains("{callId}");
        }

        boolean hasChild() {
            return pattern.contains("{runId}") || pattern.contains("{documentId}") || reportsCost();
        }

        @Override
        public String toString() {
            return method + " " + pattern;
        }
    }
}
