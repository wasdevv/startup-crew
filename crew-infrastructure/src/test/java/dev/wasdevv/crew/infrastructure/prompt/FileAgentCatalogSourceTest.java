package dev.wasdevv.crew.infrastructure.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FileAgentCatalogSourceTest {

    private static final String SETTINGS = """
            department: idea
            position: 1
            name: Teste
            mission: Testar o catálogo.
            dependsOn: []
            tools: [search_knowledge]
            effort: low
            maxTurns: 3
            promptVersion: 7
            decides: false
            """;
    private static final String TASK = "{{today}} {{venture}} {{preferences}} {{review}}";

    @TempDir
    private Path root;

    @BeforeEach
    void writeAgent() throws IOException {
        write("_shared/rules.md", "Regra comum");
        write("sample/agent.yaml", SETTINGS);
        write("sample/system.md", "{{shared.rules}} para {{agent.name}}");
        write("sample/task.md", TASK);
    }

    @Test
    void theEmbeddedCrewIsValid() {
        AgentCatalog catalog = FileAgentCatalogSource.embedded().catalog();

        assertThat(catalog.all()).extracting(AgentDefinition::id)
                .containsExactly("problem-scout", "buyer-calls", "market-size", "rival-check", "go-or-no-go");
        assertThat(catalog.all()).extracting(AgentDefinition::department).containsOnly("idea");
        assertThat(catalog.isReady("market-size", Set.of("problem-scout"))).isTrue();
        assertThat(catalog.isReady("rival-check", Set.of("problem-scout"))).isTrue();
        assertThat(catalog.get("go-or-no-go").dependsOn())
                .containsExactlyInAnyOrder("problem-scout", "buyer-calls", "market-size", "rival-check");
        assertThat(catalog.get("go-or-no-go").tools()).containsExactly(AgentTool.SEARCH_KNOWLEDGE);
        assertThat(catalog.all()).filteredOn(AgentDefinition::decides).extracting(AgentDefinition::id)
                .containsExactly("go-or-no-go");
        assertThat(catalog.all()).allSatisfy(agent ->
                assertThat(agent.promptVersion()).matches(agent.id() + "/1-[0-9a-f]{8}"));
    }

    @Test
    void anExternalDirectoryReplacesTheEmbeddedCrew() {
        FileAgentCatalogSource source = load();

        assertThat(source.catalog().all()).extracting(AgentDefinition::id).containsExactly("sample");
        assertThat(source.templates("sample").system()).isEqualTo("Regra comum para Teste");
    }

    @Test
    void theVersionFollowsTheContent() throws IOException {
        String original = version();

        assertThat(version()).isEqualTo(original).startsWith("sample/7-");
        write("sample/task.md", TASK.replace(" ", "\r\n"));
        String multiline = version();
        write("sample/task.md", TASK.replace(" ", "\n"));
        assertThat(version()).isEqualTo(multiline).isNotEqualTo(original);
        write("sample/task.md", TASK);
        assertThat(version()).isEqualTo(original);
        write("_shared/rules.md", "Outra regra");
        assertThat(version()).isNotEqualTo(original);
        write("_shared/rules.md", "Regra comum");
        write("sample/agent.yaml", SETTINGS.replace("effort: low", "effort: max"));
        assertThat(version()).isNotEqualTo(original);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "effort: low       | effort: huge       | campo 'effort' tem o valor desconhecido 'huge'",
        "[search_knowledge]| [shell]            | campo 'tools' tem o valor desconhecido 'shell'",
        "[search_knowledge]| search_knowledge   | campo 'tools' precisa ser uma lista",
        "[search_knowledge]| [web_search, web_search] | campo 'tools' tem item repetido",
        "maxTurns: 3       | maxTurns: 0        | campo 'maxTurns' precisa ser um número inteiro",
        "maxTurns: 3       | maxTurns: '3'      | campo 'maxTurns' precisa ser um número inteiro",
        "maxTurns: 3       | turns: 3           | campo 'turns' não existe",
        "decides: false    | decides: talvez    | campo 'decides' precisa ser true ou false",
        "name: Teste       | name:              | campo 'name' é obrigatório",
        "department: idea  | department: 5      | campo 'department' precisa ser um texto",
        "position: 1       | name: Outro        | YAML inválido",
        "name: Teste       | name: !!java.net.URL [x] | YAML inválido",
        "dependsOn: []     | dependsOn: [ghost] | campo 'dependsOn'",
        "dependsOn: []     | dependsOn: [sample] | variável"
    })
    void explainsWhichFieldIsWrong(String current, String replacement, String message) throws IOException {
        write("sample/agent.yaml", SETTINGS.replace(current, replacement));
        if (replacement.contains("ghost")) {
            write("sample/task.md", TASK + " {{inputs}}");
        }

        assertThatThrownBy(this::load)
                .isInstanceOf(PromptConfigurationException.class)
                .hasMessageContaining(root.toString())
                .hasMessageContaining(message);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "sample/system.md | Olá {{ghost}}       | variável desconhecida aqui: {{ghost}}",
        "sample/system.md | Hoje é {{today}}    | variável desconhecida aqui: {{today}}",
        "sample/system.md | Olá {{ agent.name }} | variável mal escrita",
        "sample/system.md | Olá {{agent.name    | variável mal escrita",
        "sample/system.md | '  '                | o arquivo está vazio",
        "sample/task.md   | {{venture}} {{review}} | falta a variável {{preferences}}",
        "_shared/rules.md | {{venture}}         | um texto comum não pode ter variáveis"
    })
    void explainsWhichTemplateIsWrong(String file, String content, String message) throws IOException {
        write(file, content);

        assertThatThrownBy(this::load)
                .isInstanceOf(PromptConfigurationException.class)
                .hasMessageContaining(file)
                .hasMessageContaining(message);
    }

    @Test
    void explainsMissingFilesFoldersAndInvalidIds() throws IOException {
        Files.delete(root.resolve("sample/task.md"));
        assertThatThrownBy(this::load).hasMessageContaining("sample/task.md: arquivo obrigatório");

        write("sample/task.md", TASK);
        Files.move(root.resolve("sample"), root.resolve("Sample Two"));
        assertThatThrownBy(this::load).hasMessageContaining("Sample Two/agent.yaml: Identificador");

        assertThatThrownBy(() -> FileAgentCatalogSource.directory(root.resolve("ghost")))
                .hasMessageContaining("crew.prompts.directory");
    }

    private FileAgentCatalogSource load() {
        return FileAgentCatalogSource.directory(root);
    }

    private String version() {
        return load().catalog().get("sample").promptVersion();
    }

    private void write(String path, String content) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
