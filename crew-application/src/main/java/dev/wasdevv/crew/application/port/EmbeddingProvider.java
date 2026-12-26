package dev.wasdevv.crew.application.port;

import java.util.List;

public interface EmbeddingProvider {

    int DIMENSIONS = 768;

    String model();

    List<float[]> embedDocuments(List<String> texts);

    float[] embedQuery(String text);
}
