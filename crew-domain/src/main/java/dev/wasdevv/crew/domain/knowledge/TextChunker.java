package dev.wasdevv.crew.domain.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public final class TextChunker {

    private static final Pattern PARAGRAPH = Pattern.compile("\\n[\\s\\u00a0]*\\n");
    private static final Pattern SPACES = Pattern.compile("[\\s\\u00a0]+");
    private static final String SENTENCE_MARKS = ".!?…";
    private static final String CLOSERS = "\"'”’»)]*_";

    private final int size;
    private final int overlap;

    public TextChunker(int size, int overlap) {
        if (size < 2 || overlap < 0 || overlap >= size / 2) {
            throw new IllegalArgumentException("overlap must be in [0, size / 2)");
        }
        this.size = size;
        this.overlap = overlap;
    }

    public List<Chunk> split(List<Passage> passages) {
        List<Chunk> chunks = new ArrayList<>();
        for (Passage passage : passages) {
            for (String text : split(passage.text())) {
                chunks.add(new Chunk(chunks.size(), passage.location(), text));
            }
        }
        return List.copyOf(chunks);
    }

    private List<String> split(String raw) {
        String text = normalize(raw);
        List<String> pieces = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = endOf(text, start);
            pieces.add(text.substring(start, end).strip());
            start = end == text.length() ? end : nextStart(text, end);
        }
        return pieces;
    }

    private int endOf(String text, int start) {
        int limit = start + size;
        if (limit >= text.length()) {
            return text.length();
        }
        int earliest = start + size / 2;
        for (int cut = limit; cut > earliest; cut--) {
            if (endsSentence(text, cut)) {
                return cut;
            }
        }
        for (int cut = limit; cut > earliest; cut--) {
            if (Character.isWhitespace(text.charAt(cut))) {
                return cut;
            }
        }
        return Character.isLowSurrogate(text.charAt(limit)) ? limit - 1 : limit;
    }

    private int nextStart(String text, int end) {
        int earliest = end - overlap;
        for (int begin = earliest; begin < end; begin++) {
            if (endsSentence(text, begin)) {
                return skipSpaces(text, begin);
            }
        }
        for (int begin = earliest; begin < end; begin++) {
            if (Character.isWhitespace(text.charAt(begin))) {
                return skipSpaces(text, begin);
            }
        }
        return skipSpaces(text, end);
    }

    private static boolean endsSentence(String text, int cut) {
        if (!Character.isWhitespace(text.charAt(cut))) {
            return false;
        }
        if (text.charAt(cut) == '\n') {
            return true;
        }
        int last = cut - 1;
        while (last > 0 && CLOSERS.indexOf(text.charAt(last)) >= 0) {
            last--;
        }
        return last >= 0 && SENTENCE_MARKS.indexOf(text.charAt(last)) >= 0;
    }

    private static int skipSpaces(String text, int index) {
        int next = index;
        while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
            next++;
        }
        return next;
    }

    private static String normalize(String raw) {
        List<String> paragraphs = new ArrayList<>();
        for (String paragraph : PARAGRAPH.split(raw.replace("\r\n", "\n"))) {
            String text = SPACES.matcher(paragraph).replaceAll(" ").strip();
            if (!text.isEmpty()) {
                paragraphs.add(text);
            }
        }
        return String.join("\n\n", paragraphs);
    }
}
