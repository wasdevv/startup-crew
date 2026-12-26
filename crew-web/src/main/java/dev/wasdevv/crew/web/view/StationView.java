package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.application.crew.CrewService.Station;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public record StationView(
        String id,
        String name,
        String department,
        String mission,
        int color,
        Set<String> dependsOn,
        String state,
        String waitingFor,
        boolean outdated,
        String startAction,
        boolean suggested,
        UUID runId,
        int revision,
        String cost,
        long claims,
        long unsupportedClaims,
        String stopReason,
        String when) {

    private static final int COLORS = 10;

    static StationView of(Station station, int index, Map<String, String> names, Formats formats) {
        Optional<AgentRun> run = station.latest().map(RunSummary::run);
        Optional<RunStatus> status = run.map(AgentRun::status);
        String startAction = !station.ready() ? null : status.map(StationView::restart).orElse("start");
        boolean settled = status.filter(value -> value == RunStatus.APPROVED).isPresent() && !station.outdated();
        return new StationView(
                station.agent().id(),
                station.agent().name(),
                station.agent().department(),
                station.agent().mission(),
                index % COLORS,
                station.agent().dependsOn(),
                state(status, station),
                station.waitingFor().stream()
                        .map(agent -> names.getOrDefault(agent, agent))
                        .collect(Collectors.joining(", ")),
                station.outdated(),
                startAction,
                startAction != null && !settled,
                run.map(AgentRun::id).orElse(null),
                run.map(AgentRun::revision).orElse(0),
                station.latest().map(latest -> formats.cost(latest.cost(), latest.costPartial())).orElse(null),
                station.latest().map(RunSummary::claims).orElse(0L),
                station.latest().map(RunSummary::unsupportedClaims).orElse(0L),
                run.map(AgentRun::stopReason).map(Enum::name).orElse(null),
                run.map(latest -> formats.dateTime(latest.createdAt())).orElse(null));
    }

    public boolean approved() {
        return state.equals("approved");
    }

    private static String restart(RunStatus status) {
        return status == RunStatus.FAILED ? "retry" : status == RunStatus.CANCELLED ? "start" : "redo";
    }

    private static String state(Optional<RunStatus> status, Station station) {
        return status.map(States::of).orElse(station.ready() ? "ready" : "blocked");
    }

    static List<StationView> all(List<Station> stations, Formats formats) {
        Map<String, String> names = stations.stream()
                .collect(Collectors.toMap(station -> station.agent().id(), station -> station.agent().name()));
        return IntStream.range(0, stations.size())
                .mapToObj(index -> of(stations.get(index), index, names, formats))
                .toList();
    }
}
