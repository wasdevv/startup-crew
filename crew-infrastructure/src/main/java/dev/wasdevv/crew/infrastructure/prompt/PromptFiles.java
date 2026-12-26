package dev.wasdevv.crew.infrastructure.prompt;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

final class PromptFiles {

    private static final String ROOT = "agents";

    private final String origin;
    private final SortedMap<String, SortedMap<String, String>> folders;

    private PromptFiles(String origin, SortedMap<String, SortedMap<String, String>> folders) {
        this.origin = origin;
        this.folders = folders;
        if (folders.isEmpty()) {
            throw new PromptConfigurationException(origin, "nenhuma pasta de agente encontrada");
        }
    }

    static PromptFiles embedded() {
        SortedMap<String, SortedMap<String, String>> folders = new TreeMap<>();
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources("classpath:" + ROOT + "/*/*.*")) {
                String[] path = resource.getURL().getPath().split("/");
                String folder = path[path.length - 2];
                String name = path[path.length - 1];
                if (isPromptFile(name)) {
                    try (InputStream content = resource.getInputStream()) {
                        add(folders, folder, name, decode(ROOT + "/" + folder + "/" + name, content.readAllBytes()));
                    }
                }
            }
        } catch (IOException error) {
            throw new PromptConfigurationException(ROOT, "não foi possível ler o catálogo embutido", error);
        }
        return new PromptFiles(ROOT, folders);
    }

    static PromptFiles directory(Path root) {
        if (!Files.isDirectory(root)) {
            throw new PromptConfigurationException(
                    root.toString(), "a pasta indicada em crew.prompts.directory não existe");
        }
        SortedMap<String, SortedMap<String, String>> folders = new TreeMap<>();
        try (Stream<Path> children = Files.list(root)) {
            for (Path folder : children.filter(Files::isDirectory).filter(PromptFiles::isVisible).toList()) {
                folders.put(name(folder), new TreeMap<>());
                try (Stream<Path> files = Files.list(folder)) {
                    for (Path file : files.filter(Files::isRegularFile).toList()) {
                        if (isPromptFile(name(file))) {
                            add(folders, name(folder), name(file), decode(file.toString(), Files.readAllBytes(file)));
                        }
                    }
                }
            }
        } catch (IOException error) {
            throw new PromptConfigurationException(root.toString(), "não foi possível ler a pasta", error);
        }
        return new PromptFiles(root.toString(), folders);
    }

    Iterable<String> folders() {
        return folders.keySet();
    }

    Map<String, String> in(String folder) {
        return folders.getOrDefault(folder, new TreeMap<>());
    }

    String read(String folder, String name) {
        String content = in(folder).get(name);
        if (content == null) {
            throw new PromptConfigurationException(location(folder, name), "arquivo obrigatório não encontrado");
        }
        if (content.isBlank()) {
            throw new PromptConfigurationException(location(folder, name), "o arquivo está vazio");
        }
        return content;
    }

    String location(String folder, String name) {
        return origin + "/" + folder + "/" + name;
    }

    private static void add(
            SortedMap<String, SortedMap<String, String>> folders, String folder, String name, String content) {
        folders.computeIfAbsent(folder, key -> new TreeMap<>()).put(name, content);
    }

    private static String decode(String location, byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString()
                    .replace("\r\n", "\n");
        } catch (CharacterCodingException error) {
            throw new PromptConfigurationException(location, "o arquivo não está em UTF-8", error);
        }
    }

    private static boolean isPromptFile(String name) {
        return !name.startsWith(".") && (name.endsWith(".md") || name.endsWith(".yaml"));
    }

    private static boolean isVisible(Path path) {
        return !name(path).startsWith(".");
    }

    private static String name(Path path) {
        return path.getFileName().toString();
    }
}
