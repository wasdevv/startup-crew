package dev.wasdevv.crew.web.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

final class EvaluationFiles {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private EvaluationFiles() {}

    static <T> List<T> read(String folder, Class<T> type) {
        try {
            List<T> cases = new ArrayList<>();
            for (Resource file : new PathMatchingResourcePatternResolver()
                    .getResources("classpath:evals/" + folder + "/*.json")) {
                cases.add(JSON.readValue(file.getURL(), type));
            }
            if (cases.isEmpty()) {
                throw new IllegalStateException("Nenhum caso em evals/" + folder);
            }
            return cases;
        } catch (IOException error) {
            throw new IllegalStateException("Caso inválido em evals/" + folder, error);
        }
    }
}
