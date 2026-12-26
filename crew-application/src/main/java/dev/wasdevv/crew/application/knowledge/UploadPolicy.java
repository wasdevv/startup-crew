package dev.wasdevv.crew.application.knowledge;

import dev.wasdevv.crew.domain.DomainException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

final class UploadPolicy {

    private static final int MAX_NAME = 120;
    private static final int PDF_HEADER_WINDOW = 1024;
    private static final String PDF_HEADER = "%PDF-";
    private static final Set<String> EXTENSIONS = Set.of("pdf", "txt", "md");

    private final int maxBytes;

    UploadPolicy(int maxBytes) {
        this.maxBytes = maxBytes;
    }

    String accept(String fileName, byte[] content) {
        String name = sanitize(fileName);
        if (content == null || content.length == 0) {
            throw new DomainException("knowledge.empty_file", "O arquivo está vazio");
        }
        if (content.length > maxBytes) {
            throw new DomainException("knowledge.file_too_large", "O arquivo passa do limite de " + readableLimit());
        }
        String header = new String(
                content, 0, Math.min(content.length, PDF_HEADER_WINDOW), StandardCharsets.ISO_8859_1);
        boolean matches = name.endsWith(".pdf")
                ? header.contains(PDF_HEADER)
                : !header.startsWith(PDF_HEADER) && looksLikeText(content);
        if (!matches) {
            throw new DomainException(
                    "knowledge.content_mismatch", "O conteúdo do arquivo não corresponde à extensão dele");
        }
        return name;
    }

    private static String sanitize(String fileName) {
        String path = fileName == null ? "" : fileName;
        String last = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
        String clean = Normalizer.normalize(last, Normalizer.Form.NFC)
                .replaceAll("[\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]", " ")
                .replaceAll("[<>:\"|?*]", "_")
                .replaceAll("\\s+", " ")
                .strip();
        int dot = clean.lastIndexOf('.');
        String extension = dot < 0 ? "" : clean.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!EXTENSIONS.contains(extension)) {
            throw new DomainException("knowledge.unsupported_type", "Envie um arquivo PDF, TXT ou MD");
        }
        String base = clean.substring(0, dot).strip();
        int max = MAX_NAME - extension.length() - 1;
        if (base.length() > max) {
            base = base.substring(0, Character.isLowSurrogate(base.charAt(max)) ? max - 1 : max).strip();
        }
        return (base.isEmpty() ? "documento" : base) + "." + extension;
    }

    private static boolean looksLikeText(byte[] content) {
        for (byte value : content) {
            boolean control = value >= 0 && value < 0x20 || value == 0x7f;
            if (control && value != '\t' && value != '\n' && value != '\r' && value != '\f') {
                return false;
            }
        }
        return true;
    }

    private String readableLimit() {
        return maxBytes >= 1024 * 1024 ? maxBytes / (1024 * 1024) + " MB" : maxBytes + " bytes";
    }
}
