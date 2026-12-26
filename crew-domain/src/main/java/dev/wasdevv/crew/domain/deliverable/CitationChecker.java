package dev.wasdevv.crew.domain.deliverable;

import dev.wasdevv.crew.domain.source.Source;
import java.text.Normalizer;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class CitationChecker {

    private static final int MINIMUM_PART_LENGTH = 10;

    private static final Pattern DOUBLE_QUOTES = Pattern.compile("[“”„‟«»]|''");
    private static final Pattern SINGLE_QUOTES = Pattern.compile("[‘’‚‛′`´]");
    private static final Pattern HYPHENS = Pattern.compile("[‐‑‒–—―−]");
    private static final Pattern INVISIBLE = Pattern.compile("[\\u00AD\\u200B-\\u200D\\u2060\\uFEFF]");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern ELLIPSIS = Pattern.compile("\\[\\s*\\.{3,}\\s*]|\\(\\s*\\.{3,}\\s*\\)|\\.{3,}");
    private static final Pattern OUTER_QUOTES = Pattern.compile("^[\"'\\s]+|[\"'\\s]+$");

    public Deliverable check(Deliverable deliverable, Collection<Source> sources) {
        Map<String, Source> byRef = new HashMap<>();
        sources.forEach(source -> byRef.put(source.ref(), source));
        Map<String, String> normalizedTexts = new HashMap<>();
        List<Claim> claims = deliverable.claims().stream()
                .map(claim -> new Claim(
                        claim.text(),
                        claim.kind(),
                        claim.citations().stream()
                                .map(citation -> check(citation, byRef, normalizedTexts))
                                .toList()))
                .toList();
        return deliverable.withClaims(claims);
    }

    private static Citation check(
            Citation citation, Map<String, Source> byRef, Map<String, String> normalizedTexts) {
        String ref = citation.sourceRef() == null ? "" : citation.sourceRef().strip();
        Source source = byRef.get(ref);
        CitationStatus status;
        if (source == null) {
            status = CitationStatus.SOURCE_NOT_FOUND;
        } else if (!source.hasText()) {
            status = CitationStatus.SOURCE_WITHOUT_TEXT;
        } else {
            String text = normalizedTexts.computeIfAbsent(ref, key -> normalize(source.text()));
            status = contains(text, citation.quote()) ? CitationStatus.VERIFIED : CitationStatus.QUOTE_NOT_FOUND;
        }
        return new Citation(ref, citation.quote(), status);
    }

    private static boolean contains(String text, String quote) {
        if (quote == null) {
            return false;
        }
        String trimmed = OUTER_QUOTES.matcher(normalize(quote)).replaceAll("");
        List<String> parts = Stream.of(ELLIPSIS.split(trimmed))
                .map(String::strip)
                .filter(part -> significantLength(part) > 0)
                .toList();
        if (parts.isEmpty() || parts.stream().anyMatch(part -> significantLength(part) < MINIMUM_PART_LENGTH)) {
            return false;
        }
        int from = 0;
        for (String part : parts) {
            int start = indexOfWhole(text, part, from);
            if (start < 0) {
                return false;
            }
            from = start + part.length();
        }
        return true;
    }

    private static int indexOfWhole(String text, String part, int from) {
        int start = text.indexOf(part, from);
        while (start >= 0) {
            if (!cuts(text, start) && !cuts(text, start + part.length())) {
                return start;
            }
            start = text.indexOf(part, start + 1);
        }
        return -1;
    }

    private static boolean cuts(String text, int boundary) {
        if (boundary <= 0 || boundary >= text.length()) {
            return false;
        }
        char before = text.charAt(boundary - 1);
        char after = text.charAt(boundary);
        if (Character.isLetterOrDigit(before) && Character.isLetterOrDigit(after)) {
            return true;
        }
        boolean cutsAfterMark = isDecimalMark(before)
                && Character.isDigit(after)
                && boundary >= 2
                && Character.isDigit(text.charAt(boundary - 2));
        boolean cutsBeforeMark = isDecimalMark(after)
                && Character.isDigit(before)
                && boundary + 1 < text.length()
                && Character.isDigit(text.charAt(boundary + 1));
        return cutsAfterMark || cutsBeforeMark;
    }

    private static boolean isDecimalMark(char value) {
        return value == ',' || value == '.';
    }

    private static long significantLength(String text) {
        return text.codePoints().filter(Character::isLetterOrDigit).count();
    }

    private static String normalize(String value) {
        String text = SINGLE_QUOTES.matcher(value).replaceAll("'");
        text = Normalizer.normalize(text, Normalizer.Form.NFKC);
        text = INVISIBLE.matcher(text).replaceAll("");
        text = DOUBLE_QUOTES.matcher(text).replaceAll("\"");
        text = HYPHENS.matcher(text).replaceAll("-");
        text = SPACES.matcher(text).replaceAll(" ");
        return text.strip().toLowerCase(Locale.ROOT);
    }
}
