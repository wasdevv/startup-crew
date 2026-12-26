package dev.wasdevv.crew.infrastructure.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import dev.wasdevv.crew.application.port.TextExtractor.ExtractedSection;
import dev.wasdevv.crew.domain.DomainException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

class DocumentTextExtractorTest {

    private final DocumentTextExtractor extractor = new DocumentTextExtractor(3, 500);

    @Test
    void readsEachPdfPageWithItsNumber() throws IOException {
        assertThat(extractor.extract("a.pdf", pdf(null, "Mercado de padarias", "", "Concorrência")))
                .extracting(ExtractedSection::location, section -> section.text().strip())
                .containsExactly(tuple("página 1", "Mercado de padarias"), tuple("página 3", "Concorrência"));
    }

    @Test
    void explainsWhyAPdfIsRefused() throws IOException {
        AccessPermission noCopy = new AccessPermission();
        noCopy.setCanExtractContent(false);

        assertRefused(
                pdf(new StandardProtectionPolicy("dono", "senha", new AccessPermission()), "x"),
                "knowledge.protected_pdf");
        assertRefused(pdf(new StandardProtectionPolicy("dono", "", noCopy), "x"), "knowledge.protected_pdf");
        assertRefused(pdf(null, "", ""), "knowledge.no_text");
        assertRefused(pdf(null, "1", "2", "3", "4"), "knowledge.too_many_pages");
        assertRefused(pdf(null, "x".repeat(400), "y".repeat(400)), "knowledge.too_long");
        assertRefused(Arrays.copyOf(pdf(null, "texto"), 60), "knowledge.corrupted_pdf");
        assertRefused("%PDF-1.7 lixo".getBytes(StandardCharsets.UTF_8), "knowledge.corrupted_pdf");
    }

    @Test
    void keepsTheHeadingPathOfMarkdown() {
        String text = """
                Abertura
                # Mercado
                Grande
                ## Preço #
                ```
                # comentário
                ```
                # Riscos
                Poucos
                """;

        assertThat(extractor.extract("a.md", text.getBytes(StandardCharsets.UTF_8)))
                .extracting(ExtractedSection::location, ExtractedSection::text)
                .containsExactly(
                        tuple("início", "Abertura\n"),
                        tuple("Mercado", "Mercado\n\nGrande\n"),
                        tuple("Mercado › Preço", "Preço\n\n```\n# comentário\n```\n"),
                        tuple("Riscos", "Riscos\n\nPoucos\n"));
    }

    @Test
    void readsUtf8WithMarkAndWindowsText() {
        assertThat(extractor.extract("a.txt", "\uFEFFpreço".getBytes(StandardCharsets.UTF_8)))
                .containsExactly(new ExtractedSection("texto", "preço"));
        assertThat(extractor.extract("a.txt", "preço “bom”".getBytes(Charset.forName("windows-1252"))))
                .containsExactly(new ExtractedSection("texto", "preço “bom”"));
    }

    private void assertRefused(byte[] content, String code) {
        assertThatThrownBy(() -> extractor.extract("a.pdf", content))
                .isInstanceOfSatisfying(DomainException.class, error -> assertThat(error.code()).isEqualTo(code));
    }

    private static byte[] pdf(StandardProtectionPolicy protection, String... pages) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream target = new ByteArrayOutputStream()) {
            for (String text : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                    stream.newLineAtOffset(50, 700);
                    stream.showText(text);
                    stream.endText();
                }
            }
            if (protection != null) {
                document.protect(protection);
            }
            document.save(target);
            return target.toByteArray();
        }
    }
}
