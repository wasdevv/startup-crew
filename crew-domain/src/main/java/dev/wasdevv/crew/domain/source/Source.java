package dev.wasdevv.crew.domain.source;

public record Source(String ref, SourceType type, String title, String location, String text) {

    public boolean hasText() {
        return text != null && !text.isBlank();
    }
}
