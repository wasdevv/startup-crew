package dev.wasdevv.crew.web.integration;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.application.port.UserAccount;
import dev.wasdevv.crew.application.port.UserRepository;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import dev.wasdevv.crew.web.fake.Samples;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.util.HtmlUtils;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class TypedInputIT extends RunningApplication {

    private static final String EMAIL = "fundadora@exemplo.test";
    private static final String PASSWORD = "senha-de-teste-longa";
    private static final String TYPED = "Ação já: pão, maçã e 日本 🚀👍🏽";
    private static final String NUL = "\u0000";
    private static final Pattern TOKEN = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern ALERT = Pattern.compile("role=\"alert\"[^>]*>([^<]+)<");

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private DeliverableRepository deliverables;

    private TestDatabase database;
    private HttpClient browser;
    private UUID owner;
    private UUID venture;

    @BeforeEach
    void signIn() throws Exception {
        database = TestDatabase.clean();
        owner = UUID.randomUUID();
        users.insert(new UserAccount(owner, EMAIL, encoder.encode(PASSWORD)));
        venture = database.seedVenture(owner);
        browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        assertThat(login(EMAIL, PASSWORD).location()).endsWith("/ventures");
    }

    @AfterEach
    void closeBrowser() {
        browser.close();
    }

    static List<Field> textFields() {
        return List.of(
                new Field(Form.CREATE, "name", "name", 120, "Dê um nome à startup."),
                new Field(Form.CREATE, "pitch", "pitch", 4000, "Descreva a ideia."),
                new Field(Form.CREATE, "market", "market", 200, null),
                new Field(Form.CREATE, "extraInstructions", "extra_instructions", 2000, null),
                new Field(Form.SETTINGS, "extraInstructions", "extra_instructions", 2000, null),
                new Field(Form.CHANGES, "feedback", "feedback", 4000, "Escreva o que precisa mudar."));
    }

    @ParameterizedTest
    @MethodSource("textFields")
    void storesAccentsAndEmojiUpToTheLimit(Field field) throws Exception {
        String longest = TYPED + "🚀".repeat((field.limit() - TYPED.length()) / 2);

        assertSaved(field, TYPED, TYPED);
        assertSaved(field, longest, longest);
    }

    @ParameterizedTest
    @MethodSource("textFields")
    void refusesTextOverTheLimitWithoutLosingIt(Field field) throws Exception {
        String typed = "é".repeat(field.limit() + 1);

        Answer answer = submit(field, typed);

        assertThat(answer.status()).isEqualTo(422);
        assertThat(answer.alert()).contains("passa de " + field.limit() + " caracteres");
        assertThat(answer.body()).contains(typed);
    }

    @ParameterizedTest
    @MethodSource("textFields")
    void answersEmptyText(Field field) throws Exception {
        for (String empty : List.of("", " \r\n\t ", NUL, " " + NUL + " ")) {
            if (field.required() == null) {
                assertSaved(field, empty, "");
            } else {
                Answer answer = submit(field, empty);
                assertThat(answer.status()).isEqualTo(422);
                assertThat(answer.alert()).isEqualTo(field.required());
            }
        }
    }

    @ParameterizedTest
    @MethodSource("textFields")
    void removesTheCharacterPostgresCannotStore(Field field) throws Exception {
        assertSaved(field, NUL + "Pão" + NUL + " 🚀" + NUL, "Pão 🚀");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''        | Escreva o teto como um valor em dólares
            nul       | Escreva o teto como um valor em dólares
            cinco é 🚀 | Escreva o teto como um valor em dólares
            99999999  | Escreva o teto como um valor em dólares
            10000,01  | O teto de gasto precisa ficar entre
            0         | O teto de gasto precisa ficar entre
            """)
    void refusesUnusableBudget(String typed, String expected) throws Exception {
        String budget = typed.replace("nul", "5" + NUL + "x");
        for (Form form : List.of(Form.CREATE, Form.SETTINGS)) {
            Answer answer = submit(form, "budget", budget);
            assertThat(answer.status()).as(form.name()).isEqualTo(422);
            assertThat(answer.alert()).as(form.name()).startsWith(expected);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''        | Digite o valor cobrado
            nul       | Escreva um valor em dólares
            cinco é 🚀 | Escreva um valor em dólares
            -1        | Escreva um valor em dólares
            1.234     | Use vírgula para separar os centavos
            1000,01   | O custo de uma chamada não pode passar de
            """)
    void refusesUnusableReportedCost(String typed, String expected) throws Exception {
        long call = callWithUnknownCost();
        String value = typed.replace("nul", "5" + NUL + "x");

        Answer page = follow(post("/ventures/" + venture + "/calls/" + call + "/cost", Map.of("value", value)));

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body()).contains(expected);
        assertThat(database.jdbc()
                        .sql("SELECT count(*) FROM llm_calls WHERE reported_cost_micros IS NULL")
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    void refusesUnusableCredentials() throws Exception {
        String longest = "é🚀".repeat(2000);
        List<List<String>> attempts = List.of(
                List.of("", ""), List.of(NUL, PASSWORD), List.of(EMAIL + NUL, PASSWORD + NUL),
                List.of("joão🚀@exemplo.test", TYPED), List.of(longest, longest), List.of(EMAIL, longest),
                List.of(EMAIL, NUL));
        for (List<String> attempt : attempts) {
            Answer answer = login(attempt.getFirst(), attempt.getLast());
            assertThat(answer.location()).endsWith("/login?error");
        }
        browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        assertThat(get("/login?error").alert()).isEqualTo("E-mail ou senha incorretos.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Reunião de avaliação.txt", "Entrevista 🚀 日本.md", "COTAÇÃO.TXT"})
    void storesFileNameWithAccentsAndEmoji(String name) throws Exception {
        Answer page = follow(upload(name, "Falta sem aviso"));

        String stored = name.replace(".TXT", ".txt");
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body()).contains("já pode ser consultado pelos agentes", stored);
        assertThat(documentNames()).containsExactly(stored);
    }

    @ParameterizedTest
    @ValueSource(ints = {116, 117, 255, 1000})
    void shortensLongFileNames(int length) throws Exception {
        for (String letter : List.of("a", "ã", "🚀")) {
            String name = letter.repeat(length / letter.length()) + ".txt";

            Answer page = follow(upload(name, "Conteúdo de " + letter + length));

            assertThat(page.status()).as(letter + length).isEqualTo(200);
            assertThat(page.body()).as(letter + length).contains("já pode ser consultado pelos agentes");
        }
        assertThat(documentNames()).hasSize(3).allSatisfy(name ->
                assertThat(name).hasSizeLessThanOrEqualTo(120).endsWith(".txt").doesNotContain("?", "\uFFFD"));
    }

    @Test
    void refusesFileNameWithTheCharacterPostgresCannotStore() throws Exception {
        Answer page = upload("notas" + NUL + " da reunião.txt", "Falta sem aviso");

        assertThat(page.status()).isEqualTo(400);
        assertThat(page.alert()).contains("troque o nome dele");
        assertThat(documentNames()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ''        | ''    | Escolha um arquivo com conteúdo para enviar.
            ''        | texto | Envie um arquivo PDF, TXT ou MD
            vazio.txt | ''    | Escolha um arquivo com conteúdo para enviar.
            nul       | texto | Envie um arquivo PDF, TXT ou MD
            .txt      | nul   | O conteúdo do arquivo não corresponde à extensão dele
            ação🚀    | texto | Envie um arquivo PDF, TXT ou MD
            """)
    void refusesUnusableFile(String name, String content, String expected) throws Exception {
        Answer page = follow(upload(name.replace("nul", NUL), content.replace("nul", "a" + NUL + "b")));

        assertThat(page.alert()).isEqualTo(expected);
        assertThat(documentNames()).isEmpty();
    }

    private void assertSaved(Field field, String typed, String expected) throws Exception {
        Answer answer = submit(field, typed);

        assertThat(answer.status()).as(answer.alert()).isEqualTo(302);
        String stored = database.jdbc().sql(field.form().stored.formatted(field.column())).query(String.class).single();
        assertThat(stored).isEqualTo(expected);
        assertThat(follow(answer).status()).isEqualTo(200);
    }

    private Answer submit(Field field, String typed) throws Exception {
        return submit(field.form(), field.name(), typed);
    }

    private Answer submit(Form form, String field, String typed) throws Exception {
        Map<String, String> values = new LinkedHashMap<>(form.valid);
        values.put(field, typed);
        String path = switch (form) {
            case CREATE -> "/ventures";
            case SETTINGS -> "/ventures/" + venture + "/settings";
            case CHANGES -> "/ventures/" + venture + "/runs/" + awaitingReview() + "/changes";
        };
        return post(path, values);
    }

    private UUID awaitingReview() {
        database.jdbc().sql("DELETE FROM agent_runs").update();
        UUID run = database.seedRun(venture, "problem-scout", 1, "AWAITING_REVIEW");
        deliverables.save(run, Samples.market());
        return run;
    }

    private long callWithUnknownCost() {
        UUID run = database.seedRun(venture, "problem-scout", 1, "FAILED");
        return database.jdbc()
                .sql("""
                        INSERT INTO llm_calls (
                            venture_id, run_id, model, input_tokens, output_tokens, cache_read_tokens,
                            cache_write_tokens, web_searches, stop_reason, created_at)
                        VALUES (:venture, :run, 'simulated', 10, 10, 0, 0, 0, 'end_turn', now())
                        RETURNING id
                        """)
                .param("venture", venture)
                .param("run", run)
                .query(Long.class)
                .single();
    }

    private List<String> documentNames() {
        return database.jdbc().sql("SELECT name FROM documents").query(String.class).list();
    }

    private Answer login(String email, String password) throws Exception {
        HttpClient visitor = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        HttpClient signedIn = browser;
        browser = visitor;
        Answer answer = send(form("/login", Map.of("email", email, "password", password), token("/login")));
        if (!answer.location().endsWith("/ventures")) {
            browser = signedIn;
        }
        return answer;
    }

    private Answer post(String path, Map<String, String> values) throws Exception {
        return send(form(path, values, token("/ventures/new")));
    }

    private HttpRequest form(String path, Map<String, String> values, String token) {
        Map<String, String> all = new LinkedHashMap<>(values);
        all.put("_csrf", token);
        String body = all.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private Answer upload(String name, String content) throws Exception {
        String boundary = "limite-do-formulario";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        write(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"_csrf\"\r\n\r\n"
                + token("/ventures/new") + "\r\n--" + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: text/plain\r\n\r\n" + content + "\r\n--" + boundary + "--\r\n");
        return send(HttpRequest.newBuilder(uri("/ventures/" + venture + "/documents"))
                .header("Accept", "text/html")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build());
    }

    private static void write(ByteArrayOutputStream body, String text) throws IOException {
        body.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private Answer follow(Answer answer) throws Exception {
        return answer.status() == 302 ? get(answer.location()) : answer;
    }

    private Answer get(String path) throws Exception {
        return send(HttpRequest.newBuilder(uri(path)).build());
    }

    private String token(String page) throws Exception {
        Matcher found = TOKEN.matcher(get(page).body());
        assertThat(found.find()).isTrue();
        return found.group(1);
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port).resolve(path);
    }

    private Answer send(HttpRequest request) throws Exception {
        HttpResponse<String> response =
                browser.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Answer(
                response.statusCode(),
                response.headers().firstValue("Location").orElse(""),
                HtmlUtils.htmlUnescape(response.body()));
    }

    private record Answer(int status, String location, String body) {

        private String alert() {
            Matcher found = ALERT.matcher(body);
            return found.find() ? found.group(1).strip() : "";
        }
    }

    record Field(Form form, String name, String column, int limit, String required) {

        @Override
        public String toString() {
            return form + " " + name;
        }
    }

    private enum Form {
        CREATE(
                Map.of("name", "Nova", "pitch", "Uma ideia", "budget", "5,00"),
                "SELECT %s FROM ventures ORDER BY created_at DESC LIMIT 1"),
        SETTINGS(Map.of("budget", "5,00"), "SELECT %s FROM ventures"),
        CHANGES(Map.of(), "SELECT %s FROM agent_runs WHERE revision = 2");

        private final Map<String, String> valid;
        private final String stored;

        Form(Map<String, String> valid, String stored) {
            this.valid = valid;
            this.stored = stored;
        }
    }
}
