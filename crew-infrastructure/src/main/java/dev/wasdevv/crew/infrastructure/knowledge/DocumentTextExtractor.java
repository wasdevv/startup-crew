package dev.wasdevv.crew.infrastructure.knowledge;

import dev.wasdevv.crew.application.port.TextExtractor;
import dev.wasdevv.crew.domain.DomainException;
import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DocumentTextExtractor implements TextExtractor {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentTextExtractor.class);
    private static final Pattern HEADING = Pattern.compile("^ {0,3}(#{1,6})\\s+(\\S.*?)(?:\\s+#+)?\\s*$");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(```|~~~).*");

    private final int maxPages;
    private final int maxCharacters;

    public DocumentTextExtractor(int maxPages, int maxCharacters) {
        this.maxPages = maxPages;
        this.maxCharacters = maxCharacters;
    }

    @Override
    public List<ExtractedSection> extract(String fileName, byte[] content) {
        String name = fileName.toLowerCase(Locale.ROOT);
        List<ExtractedSection> sections;
        if (name.endsWith(".pdf")) {
            sections = pdf(content);
        } else if (name.endsWith(".md")) {
            sections = markdown(decode(content));
        } else {
            sections = List.of(new ExtractedSection("texto", decode(content)));
        }
        List<ExtractedSection> filled =
                sections.stream().filter(section -> !section.text().isBlank()).toList();
        if (filled.isEmpty()) {
            throw new DomainException(
                    "knowledge.no_text", "O arquivo não tem texto legível. PDF digitalizado como imagem não é aceito");
        }
        return filled;
    }

    private List<ExtractedSection> pdf(byte[] content) {
        try (PDDocument document = Loader.loadPDF(content)) {
            if (!document.getCurrentAccessPermission().canExtractContent()) {
                throw protectedPdf();
            }
            if (document.getNumberOfPages() > maxPages) {
                throw new DomainException(
                        "knowledge.too_many_pages", "O PDF passa do limite de " + maxPages + " páginas");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            List<ExtractedSection> pages = new ArrayList<>();
            int remaining = maxCharacters;
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                BoundedWriter text = new BoundedWriter(remaining);
                stripper.writeText(document, text);
                remaining -= text.length();
                pages.add(new ExtractedSection("página " + page, text.toString()));
            }
            return pages;
        } catch (InvalidPasswordException locked) {
            throw protectedPdf();
        } catch (DomainException rule) {
            throw rule;
        } catch (IOException | RuntimeException broken) {
            LOG.info("PDF recusado: {}", broken.toString());
            throw new DomainException(
                    "knowledge.corrupted_pdf", "Não foi possível ler o PDF. O arquivo parece corrompido");
        }
    }

    private String decode(byte[] content) {
        String text = decode(content, StandardCharsets.UTF_8)
                .or(() -> decode(content, Charset.forName("windows-1252")))
                .orElseThrow(() -> new DomainException(
                        "knowledge.unreadable_text", "Não reconhecemos a codificação do texto. Salve em UTF-8"));
        if (text.length() > maxCharacters) {
            throw tooLong();
        }
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static Optional<String> decode(byte[] content, Charset charset) {
        try {
            return Optional.of(charset.newDecoder().decode(ByteBuffer.wrap(content)).toString());
        } catch (CharacterCodingException wrongCharset) {
            return Optional.empty();
        }
    }

    private static List<ExtractedSection> markdown(String text) {
        List<ExtractedSection> sections = new ArrayList<>();
        String[] path = new String[6];
        String location = "início";
        StringBuilder body = new StringBuilder();
        String openFence = "";
        for (String line : text.lines().toList()) {
            Matcher fence = FENCE.matcher(line);
            if (fence.matches() && (openFence.isEmpty() || openFence.equals(fence.group(1)))) {
                openFence = openFence.isEmpty() ? fence.group(1) : "";
            }
            Matcher heading = HEADING.matcher(line);
            if (openFence.isEmpty() && heading.matches()) {
                sections.add(new ExtractedSection(location, body.toString()));
                body.setLength(0);
                int level = heading.group(1).length();
                path[level - 1] = heading.group(2);
                Arrays.fill(path, level, path.length, null);
                location = Arrays.stream(path).filter(Objects::nonNull).collect(Collectors.joining(" › "));
                body.append(heading.group(2)).append("\n\n");
            } else {
                body.append(line).append('\n');
            }
        }
        sections.add(new ExtractedSection(location, body.toString()));
        return sections;
    }

    private static DomainException protectedPdf() {
        return new DomainException(
                "knowledge.protected_pdf", "O PDF é protegido. Envie uma versão sem senha nem bloqueio de cópia");
    }

    private static DomainException tooLong() {
        return new DomainException("knowledge.too_long", "O texto é longo demais. Divida o arquivo em partes menores");
    }

    private static final class BoundedWriter extends Writer {

        private final StringWriter target = new StringWriter();
        private final int limit;

        private BoundedWriter(int limit) {
            this.limit = limit;
        }

        private int length() {
            return target.getBuffer().length();
        }

        @Override
        public void write(char[] buffer, int offset, int length) {
            if (length() + length > limit) {
                throw tooLong();
            }
            target.write(buffer, offset, length);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}

        @Override
        public String toString() {
            return target.toString();
        }
    }
}
