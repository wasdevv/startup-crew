package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.application.port.UncostedCall;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CostCallView(
        long id,
        UUID runId,
        String agent,
        int revision,
        String model,
        String at,
        String reported,
        String reportedAt) {

    public static List<CostCallView> pending(List<UncostedCall> calls, Map<String, String> names, Formats formats) {
        return calls.stream()
                .filter(call -> call.report().isEmpty())
                .map(call -> of(call, names, formats))
                .toList();
    }

    public static List<CostCallView> reported(List<UncostedCall> calls, Map<String, String> names, Formats formats) {
        return calls.stream()
                .filter(call -> call.report().isPresent())
                .map(call -> of(call, names, formats))
                .toList();
    }

    private static CostCallView of(UncostedCall call, Map<String, String> names, Formats formats) {
        return new CostCallView(
                call.id(),
                call.runId(),
                names.getOrDefault(call.agentId(), call.agentId()),
                call.revision(),
                call.model(),
                formats.time(call.at()),
                call.report().map(report -> formats.exact(report.value())).orElse(null),
                call.report().map(report -> formats.dateTime(report.at())).orElse(null));
    }
}
