package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.application.crew.CrewService.Board;
import dev.wasdevv.crew.application.port.UncostedCall;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public record BoardView(
        VentureView venture,
        List<StationView> stations,
        SpendingView spending,
        List<CostCallView> uncosted,
        TrackMap wide,
        TrackMap tall) {

    public static BoardView of(Board board, List<UncostedCall> calls, Formats formats) {
        List<StationView> stations = StationView.all(board.stations(), formats);
        Map<String, String> names = stations.stream().collect(Collectors.toMap(StationView::id, StationView::name));
        TrackLayout layout = new TrackLayout(stations);
        return new BoardView(
                VentureView.of(board.venture()),
                stations,
                SpendingView.of(board.spending(), board.venture().budget(), formats),
                CostCallView.pending(calls, names, formats),
                layout.wide(),
                layout.tall());
    }

    public boolean stopped() {
        return spending.partial() || spending.exhausted();
    }

    public long approved() {
        return stations.stream().filter(StationView::approved).count();
    }

    public long awaitingReview() {
        return stations.stream().filter(station -> station.state().equals("review")).count();
    }

    public long suggested() {
        return stations.stream().filter(StationView::suggested).count();
    }

    public boolean untouched() {
        return stations.stream().allMatch(station -> station.runId() == null);
    }
}
