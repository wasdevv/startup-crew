package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.source.Source;
import java.util.List;
import java.util.regex.Pattern;

public record SourceView(
        String ref, String type, String title, String location, String link, List<Excerpt> excerpts, String opening) {

    private static final int CONTEXT = 180;
    private static final int OPENING = 420;
    private static final int MAX_EXCERPTS = 4;
    private static final Pattern SPACES = Pattern.compile("\\s+");

    static SourceView of(Source source, List<Citation> citations) {
        String text = source.hasText() ? SPACES.matcher(source.text()).replaceAll(" ").strip() : "";
        List<Excerpt> excerpts = citations.stream()
                .filter(citation -> citation.status() == CitationStatus.VERIFIED && citation.quote() != null)
                .map(citation -> SPACES.matcher(citation.quote()).replaceAll(" ").strip())
                .filter(quote -> !quote.isEmpty())
                .distinct()
                .limit(MAX_EXCERPTS)
                .map(quote -> Excerpt.around(text, quote))
                .toList();
        return new SourceView(
                source.ref(),
                source.type().name(),
                source.title() == null || source.title().isBlank() ? source.ref() : source.title(),
                source.location(),
                SafeLinks.httpOrNull(source.location()),
                excerpts,
                excerpts.isEmpty() ? cut(text) : "");
    }

    private static String cut(String text) {
        return text.length() <= OPENING ? text : text.substring(0, boundary(text, OPENING)) + "…";
    }

    private static int boundary(String text, int index) {
        return index > 0 && index < text.length() && Character.isLowSurrogate(text.charAt(index)) ? index - 1 : index;
    }

    public record Excerpt(String before, String quote, String after) {

        static Excerpt around(String text, String quote) {
            int start = text.indexOf(quote);
            if (start < 0) {
                return new Excerpt("", quote, "");
            }
            int end = start + quote.length();
            int from = boundary(text, Math.max(0, start - CONTEXT));
            int to = boundary(text, Math.min(text.length(), end + CONTEXT));
            return new Excerpt(
                    (from > 0 ? "…" : "") + text.substring(from, start),
                    quote,
                    text.substring(end, to) + (to < text.length() ? "…" : ""));
        }
    }
}
