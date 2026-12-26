package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.application.crew.CrewService.Board;
import java.util.List;

public record BoardView(
        VentureView venture, List<StationView> stations, SpendingView spending, TrackMap wide, TrackMap tall) {

    public static BoardView of(Board board, Formats formats) {
        List<StationView> stations = StationView.all(board.stations(), formats);
        TrackLayout layout = new TrackLayout(stations);
        return new BoardView(
                VentureView.of(board.venture()),
                stations,
                SpendingView.of(board.spending(), board.venture().budget(), formats),
                layout.wide(),
                layout.tall());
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
