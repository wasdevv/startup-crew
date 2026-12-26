package dev.wasdevv.crew.domain.cost;

public record TokenUsage(long input, long output, long cacheRead, long cacheWrite, long webSearches) {

    public static final TokenUsage NONE = new TokenUsage(0, 0, 0, 0, 0);

    public TokenUsage plus(TokenUsage other) {
        return new TokenUsage(
                input + other.input,
                output + other.output,
                cacheRead + other.cacheRead,
                cacheWrite + other.cacheWrite,
                webSearches + other.webSearches);
    }
}
