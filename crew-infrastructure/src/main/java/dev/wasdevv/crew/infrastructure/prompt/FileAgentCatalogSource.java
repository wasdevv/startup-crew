package dev.wasdevv.crew.infrastructure.prompt;

import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public final class FileAgentCatalogSource implements AgentCatalogSource {

    private static final String SHARED = "_shared";
    private static final String SETTINGS_FILE = "agent.yaml";
    private static final String SYSTEM_FILE = "system.md";
    private static final String TASK_FILE = "task.md";

    private final AgentCatalog catalog;
    private final Map<String, AgentTemplates> templates;

    private FileAgentCatalogSource(PromptFiles files) {
        Map<String, String> shared = shared(files);
        List<AgentDefinition> definitions = new ArrayList<>();
        Map<String, AgentTemplates> loaded = new HashMap<>();
        for (String folder : files.folders()) {
            if (!folder.equals(SHARED)) {
                definitions.add(load(files, folder, shared, loaded));
            }
        }
        try {
            this.catalog = new AgentCatalog(definitions);
        } catch (DomainException error) {
            throw new PromptConfigurationException(
                    files.location("*", SETTINGS_FILE), "campo 'dependsOn': " + error.getMessage(), error);
        }
        this.templates = Map.copyOf(loaded);
    }

    public static FileAgentCatalogSource embedded() {
        return new FileAgentCatalogSource(PromptFiles.embedded());
    }

    public static FileAgentCatalogSource directory(Path directory) {
        return new FileAgentCatalogSource(PromptFiles.directory(directory));
    }

    @Override
    public AgentCatalog catalog() {
        return catalog;
    }

    AgentTemplates templates(String agentId) {
        catalog.get(agentId);
        return templates.get(agentId);
    }

    private static Map<String, String> shared(PromptFiles files) {
        Map<String, String> shared = new HashMap<>();
        for (String name : files.in(SHARED).keySet()) {
            if (name.endsWith(".md")) {
                String text = files.read(SHARED, name);
                String location = files.location(SHARED, name);
                if (!PromptTemplate.parse(location, text).names().isEmpty()) {
                    throw new PromptConfigurationException(location, "um texto comum não pode ter variáveis");
                }
                shared.put("shared." + name.substring(0, name.length() - ".md".length()), text.strip());
            }
        }
        return shared;
    }

    private static AgentDefinition load(
            PromptFiles files, String id, Map<String, String> shared, Map<String, AgentTemplates> loaded) {
        String location = files.location(id, SETTINGS_FILE);
        AgentDefinition declared = definition(location, id, files.read(id, SETTINGS_FILE));
        Map<String, String> fixed = new HashMap<>(shared);
        fixed.put("agent.name", declared.name());
        fixed.put("agent.mission", declared.mission());

        PromptTemplate system = template(files, id, SYSTEM_FILE, fixed, Set.of());
        PromptTemplate task = template(files, id, TASK_FILE, fixed, TemplatePromptRenderer.VARIABLES);
        Set<String> missing = new TreeSet<>(TemplatePromptRenderer.VARIABLES);
        missing.removeAll(task.names());
        missing.remove(TemplatePromptRenderer.TODAY);
        if (declared.dependsOn().isEmpty()) {
            missing.remove(TemplatePromptRenderer.INPUTS);
        }
        if (!missing.isEmpty()) {
            throw new PromptConfigurationException(
                    files.location(id, TASK_FILE), "falta a variável {{" + missing.iterator().next() + "}}");
        }

        AgentDefinition effective = withVersion(declared, version(declared, system.source(), task.source()));
        loaded.put(id, new AgentTemplates(effective.promptVersion(), system.render(Map.of()), task));
        return effective;
    }

    private static AgentDefinition definition(String location, String id, String yaml) {
        AgentSettings settings = AgentSettings.parse(location, yaml);
        try {
            return settings.toDefinition(id);
        } catch (DomainException error) {
            throw new PromptConfigurationException(location, error.getMessage(), error);
        }
    }

    private static PromptTemplate template(
            PromptFiles files, String id, String name, Map<String, String> fixed, Set<String> variables) {
        String location = files.location(id, name);
        PromptTemplate template = PromptTemplate.parse(location, files.read(id, name)).with(fixed);
        for (String variable : template.names()) {
            if (!variables.contains(variable)) {
                Set<String> allowed = new TreeSet<>(fixed.keySet());
                allowed.addAll(variables);
                throw new PromptConfigurationException(
                        location, "variável desconhecida aqui: {{" + variable + "}}; as aceitas são " + allowed);
            }
        }
        return template;
    }

    private static String version(AgentDefinition agent, String system, String task) {
        List<String> content = List.of(
                system,
                task,
                new TreeSet<>(agent.dependsOn()).toString(),
                new TreeSet<>(agent.tools()).toString(),
                agent.effort().name(),
                String.valueOf(agent.maxTurns()),
                String.valueOf(agent.decides()));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : content) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
                digest.update(bytes);
            }
            return agent.id() + "/" + agent.promptVersion() + "-" + HexFormat.of().formatHex(digest.digest(), 0, 4);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static AgentDefinition withVersion(AgentDefinition agent, String version) {
        return new AgentDefinition(
                agent.id(), agent.department(), agent.position(), agent.name(), agent.mission(), agent.dependsOn(),
                agent.tools(), version, agent.effort(), agent.maxTurns(), agent.decides());
    }
}
