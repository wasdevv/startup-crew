package dev.wasdevv.crew.domain.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class TextChunkerTest {

    @Test
    void keepsShortTextWholeWithItsLocation() {
        assertThat(new TextChunker(100, 20).split(List.of(
                        new Passage("página 1", "Primeira frase.\nSegunda   frase."),
                        new Passage("página 2", "  \n\n "),
                        new Passage("página 3", "Outra."))))
                .containsExactly(
                        new Chunk(0, "página 1", "Primeira frase. Segunda frase."),
                        new Chunk(1, "página 3", "Outra."));
    }

    @Test
    void cutsAtSentenceEndsAndOverlapsFromASentenceOrWordStart() {
        List<String> chunks =
                split(60, 25, "A padaria abre cedo. O pão sai às seis. A fila passa de dez pessoas. O café acaba.");

        assertThat(chunks).containsExactly(
                "A padaria abre cedo. O pão sai às seis.",
                "O pão sai às seis. A fila passa de dez pessoas.",
                "passa de dez pessoas. O café acaba.");
    }

    @Test
    void doesNotTakeADecimalPointForASentenceEnd() {
        assertThat(split(30, 0, "O mercado vale R$ 1.250.000 hoje em dia no Brasil"))
                .containsExactly("O mercado vale R$ 1.250.000", "hoje em dia no Brasil");
    }

    @Test
    void neverExceedsTheSizeNorLosesWords() {
        String text = IntStream.range(0, 2000)
                .mapToObj(index -> "palavra" + index + (index % 17 == 0 ? ".\n\n" : index % 5 == 0 ? ". " : " "))
                .collect(Collectors.joining());

        List<String> chunks = split(300, 60, text);

        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.length()).isBetween(1, 300));
        assertThat(String.join(" ", chunks).split("[\\s.]+")).contains(text.strip().split("[\\s.]+"));
    }

    @Test
    void splitsTextWithoutSpacesAndKeepsSurrogatePairs() {
        List<String> chunks = split(11, 0, "😀".repeat(40));

        assertThat(String.join("", chunks)).isEqualTo("😀".repeat(40));
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.length() % 2).isZero());
    }

    @Test
    void refusesAnOverlapThatWouldNotAdvance() {
        assertThatThrownBy(() -> new TextChunker(100, 50)).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<String> split(int size, int overlap, String text) {
        return new TextChunker(size, overlap)
                .split(List.of(new Passage("texto", text))).stream().map(Chunk::text).toList();
    }
}
