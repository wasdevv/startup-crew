package dev.wasdevv.crew.infrastructure.knowledge;

import dev.wasdevv.crew.application.port.EmbeddingProvider;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

public final class HashingEmbeddingProvider implements EmbeddingProvider {

    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}");
    private static final Set<String> STOPWORDS = Set.of(
            "um", "uma", "de", "da", "do", "das", "dos", "em", "no", "na", "nos", "nas", "por", "para", "com",
            "que", "se", "ao", "aos", "ou", "os", "as", "como", "qual", "quais", "quando", "onde", "ser", "sao",
            "foi", "mais", "esta", "este", "essa", "esse", "isso", "sobre", "nao", "the", "of", "and", "to", "in",
            "is", "for", "on", "it", "be");

    @Override
    public String model() {
        return "hashing-v1";
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        return texts.stream().map(HashingEmbeddingProvider::embed).toList();
    }

    @Override
    public float[] embedQuery(String text) {
        return embed(text);
    }

    private static float[] embed(String text) {
        List<String> words = words(text);
        Map<String, Integer> counts = new TreeMap<>();
        for (int index = 0; index < words.size(); index++) {
            counts.merge(words.get(index), 1, Integer::sum);
            if (index > 0) {
                counts.merge(words.get(index - 1) + "_" + words.get(index), 1, Integer::sum);
            }
        }
        double[] sums = new double[DIMENSIONS];
        counts.forEach((term, count) -> {
            int hash = mix(term.hashCode());
            double weight = (1 + Math.log(count)) * (term.indexOf('_') >= 0 ? 0.5 : 1);
            sums[Math.floorMod(hash, DIMENSIONS)] += (hash & 0x40000000) == 0 ? weight : -weight;
        });
        double norm = 0;
        for (double value : sums) {
            norm += value * value;
        }
        float[] vector = new float[DIMENSIONS];
        if (norm > 0) {
            for (int index = 0; index < DIMENSIONS; index++) {
                vector[index] = (float) (sums[index] / Math.sqrt(norm));
            }
        }
        return vector;
    }

    private static List<String> words(String text) {
        String folded = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD))
                .replaceAll("")
                .toLowerCase(Locale.ROOT);
        return NON_WORD.splitAsStream(folded)
                .filter(word -> word.length() > 1 && !STOPWORDS.contains(word))
                .map(HashingEmbeddingProvider::singular)
                .toList();
    }

    private static String singular(String word) {
        if (word.length() > 4 && word.endsWith("oes")) {
            return word.substring(0, word.length() - 3) + "ao";
        }
        if (word.length() > 3 && word.endsWith("s") && !word.endsWith("ss")) {
            return word.substring(0, word.length() - 1);
        }
        return word;
    }

    private static int mix(int value) {
        int hash = value;
        hash ^= hash >>> 16;
        hash *= 0x85ebca6b;
        hash ^= hash >>> 13;
        hash *= 0xc2b2ae35;
        hash ^= hash >>> 16;
        return hash;
    }
}
