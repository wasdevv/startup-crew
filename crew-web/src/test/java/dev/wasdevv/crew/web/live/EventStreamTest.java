package dev.wasdevv.crew.web.live;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.web.config.SecurityConfig;
import dev.wasdevv.crew.web.config.WebConfig;
import dev.wasdevv.crew.web.controller.VentureController;
import dev.wasdevv.crew.web.fake.FakeRunEvents;
import dev.wasdevv.crew.web.fake.FakeServices;
import dev.wasdevv.crew.web.fake.FakeUsers;
import dev.wasdevv.crew.web.fake.FakeVentures;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

class EventStreamTest {

    private static final String EMAIL = "admin@exemplo.test";
    private static final String PASSWORD = "senha-de-teste-longa";
    private static final Pattern TOKEN = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

    private static ServletWebServerApplicationContext server;
    private static HttpClient browser;
    private static String base;

    private final List<Connection> connections = new CopyOnWriteArrayList<>();
    private FakeRunEvents events;
    private EventStreams streams;
    private UUID venture;

    @BeforeAll
    static void startServer() throws Exception {
        server = (ServletWebServerApplicationContext) new SpringApplicationBuilder(Server.class).run(
                "--server.port=0", "--crew.admin.email=" + EMAIL, "--crew.admin.password=" + PASSWORD,
                "--crew.web.stream.heartbeat=150ms", "--crew.web.stream.max-per-user=2",
                "--crew.web.stream.max-connections=3");
        base = "http://localhost:" + server.getWebServer().getPort();
        browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        String token = token(text("/login"));
        HttpResponse<String> login = browser.send(
                HttpRequest.newBuilder(URI.create(base + "/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("email=" + encode(EMAIL) + "&password="
                                + encode(PASSWORD) + "&_csrf=" + encode(token)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(login.headers().firstValue("Location").orElseThrow()).endsWith("/ventures");
    }

    @AfterAll
    static void stopServer() {
        browser.close();
        server.close();
    }

    @BeforeEach
    void createVenture() {
        events = server.getBean(FakeRunEvents.class);
        streams = server.getBean(EventStreams.class);
        UUID owner = server.getBean(FakeUsers.class).findByEmail(EMAIL).orElseThrow().id();
        venture = server.getBean(FakeVentures.class).add(owner, "Ideia").id();
    }

    @AfterEach
    void disconnect() {
        connections.forEach(Connection::close);
        eventually(() -> streams.connections() == 0 && events.subscribers() == 0);
    }

    @Test
    void sendsNewEventsAndHeartbeats() throws Exception {
        Connection connection = connect(null);
        eventually(() -> connection.has("event:ready"));

        events.publish(venture, UUID.randomUUID(), RunEvent.Type.STARTED, "segredo do modelo");
        events.publish(UUID.randomUUID(), UUID.randomUUID(), RunEvent.Type.FAILED, "");

        eventually(() -> connection.has(":ping") && connection.ids().size() == 1);
        assertThat(connection.lines).noneMatch(line -> line.contains("segredo") || line.contains("FAILED"));
    }

    @Test
    void resumesWithoutLosingOrRepeatingWhatHappensDuringTheReplay() throws Exception {
        RunEvent seen = store();
        List<Long> missed = Stream.generate(this::store).limit(450).map(RunEvent::sequence).toList();
        RunEvent[] during = new RunEvent[1];
        events.beforeNextRead(() -> {
            during[0] = store();
            events.notifyAbout(during[0]);
        });

        Connection connection = connect(Long.toString(seen.sequence()));

        eventually(() -> during[0] != null && connection.ids().contains(during[0].sequence()));
        events.notifyAbout(during[0]);
        RunEvent last = store();
        events.notifyAbout(last);
        eventually(() -> connection.ids().contains(last.sequence()));
        assertThat(connection.ids()).containsExactlyElementsOf(
                Stream.concat(missed.stream(), Stream.of(during[0].sequence(), last.sequence())).toList());
    }

    @Test
    void noticesOutOfOrderStillArriveInOrder() throws Exception {
        RunEvent start = store();
        Connection connection = connect(Long.toString(start.sequence()));
        eventually(() -> connection.has("event:ready"));
        RunEvent first = store();
        RunEvent second = store();

        events.notifyAbout(second);
        events.notifyAbout(first);

        eventually(() -> connection.ids().size() == 2);
        assertThat(connection.ids()).containsExactly(first.sequence(), second.sequence());
    }

    @Test
    void closedBrowserReleasesTheConnection() throws Exception {
        Connection connection = connect(null);
        eventually(() -> events.subscribers() == 1);

        connection.close();

        eventually(() -> streams.connections() == 0 && events.subscribers() == 0);
    }

    @Test
    void newTabReplacesTheOldestOfTheSameAccount() throws Exception {
        Connection oldest = connect(null);
        eventually(() -> oldest.has("event:ready"));
        connect(null);
        Connection newest = connect(null);

        eventually(() -> newest.has("event:ready") && oldest.ended && streams.connections() == 2);
    }

    @Test
    void healthIsPublicAndTooLargeUploadGetsAMessage() throws Exception {
        assertThat(HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(base + "/actuator/health/readiness")).build(),
                HttpResponse.BodyHandlers.ofString()).body()).contains("UP");
        String boundary = "limite";
        String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"_csrf\"\r\n\r\n"
                + token(text("/ventures/new")) + "\r\n--" + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n\r\n";
        HttpResponse<String> response = browser.send(
                HttpRequest.newBuilder(URI.create(base + "/ventures/" + venture + "/documents"))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                head + "x".repeat(12 * 1024 * 1024) + "\r\n--" + boundary + "--\r\n"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(302);
        String target = response.headers().firstValue("Location").orElseThrow();
        assertThat(text(URI.create(base).resolve(target).toString().substring(base.length())))
                .contains("O arquivo passa do limite de 10 MB.");
    }

    private RunEvent store() {
        return events.store(venture, UUID.randomUUID(), RunEvent.Type.TOOL_CALLED, "", Instant.now());
    }

    private Connection connect(String lastEventId) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + "/ventures/" + venture + "/events"));
        if (lastEventId != null) {
            request.header("Last-Event-ID", lastEventId);
        }
        HttpResponse<InputStream> response = browser.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/event-stream");
        Connection connection = new Connection(response.body());
        connections.add(connection);
        return connection;
    }

    private static String text(String path) throws Exception {
        return browser.send(HttpRequest.newBuilder(URI.create(base + path)).build(),
                HttpResponse.BodyHandlers.ofString()).body();
    }

    private static String token(String html) {
        Matcher found = TOKEN.matcher(html);
        assertThat(found.find()).isTrue();
        return found.group(1);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void eventually(BooleanSupplier condition) {
        Instant limit = Instant.now().plus(Duration.ofSeconds(10));
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("tempo esgotado").isBefore(limit);
            try {
                Thread.sleep(20);
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
        }
    }

    @EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class})
    @Import({WebConfig.class, SecurityConfig.class, FakeServices.class})
    @ComponentScan(basePackageClasses = VentureController.class)
    static class Server {}

    private static final class Connection implements AutoCloseable {

        private final InputStream body;
        private final List<String> lines = new CopyOnWriteArrayList<>();
        private volatile boolean ended;

        private Connection(InputStream body) {
            this.body = body;
            Thread.ofVirtual().start(() -> {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                    reader.lines().forEach(lines::add);
                } catch (IOException | RuntimeException closed) {
                    lines.add("closed");
                } finally {
                    ended = true;
                }
            });
        }

        private boolean has(String line) {
            return lines.contains(line);
        }

        private List<Long> ids() {
            return lines.stream().filter(line -> line.startsWith("id:")).map(line -> Long.parseLong(line.substring(3))).toList();
        }

        @Override
        public void close() {
            try {
                body.close();
            } catch (IOException ignored) {
                lines.add("closed");
            }
        }
    }
}
