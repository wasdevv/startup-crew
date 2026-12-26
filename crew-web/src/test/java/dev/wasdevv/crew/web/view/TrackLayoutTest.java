package dev.wasdevv.crew.web.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TrackLayoutTest {

    @Test
    void dropsConnectionsAlreadyImpliedByOthers() {
        TrackMap map = new TrackLayout(List.of(
                station("a"), station("b", "a"), station("c", "a", "b"))).wide();

        assertThat(map.lines()).hasSize(2);
        assertThat(map.stops()).extracting(TrackMap.Stop::x).isSorted().doesNotHaveDuplicates();
    }

    @Test
    void longConnectionGoesAroundTheStationsInBetween() {
        TrackLayout layout = new TrackLayout(List.of(
                station("a"), station("b"), station("c", "a"), station("d", "c", "b")));

        TrackMap map = layout.wide();
        TrackMap.Stop middle = map.stops().stream().filter(stop -> stop.station().id().equals("c")).findFirst().orElseThrow();
        String around = map.lines().stream().filter(line -> line.color() == 'b').findFirst().orElseThrow().path();

        assertThat(around).contains("H" + middle.x()).doesNotContain(middle.x() + " " + middle.y());
        assertThat(layout.tall().stops()).extracting(TrackMap.Stop::y).doesNotHaveDuplicates();
    }

    @Test
    void singleStationStillHasAMap() {
        TrackLayout layout = new TrackLayout(List.of(station("a")));

        assertThat(layout.wide().stops()).hasSize(1);
        assertThat(layout.tall().height()).isPositive();
    }

    private static StationView station(String id, String... dependsOn) {
        return new StationView(id, id, "", "", id.charAt(0), Set.of(dependsOn), "blocked", "", false, null, false,
                null, 0, null, 0, 0, null, null);
    }
}
