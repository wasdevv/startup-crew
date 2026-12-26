package dev.wasdevv.crew.application.port;

import java.util.List;

public interface TextExtractor {

    List<ExtractedSection> extract(String fileName, byte[] content);

    record ExtractedSection(String location, String text) {}
}
