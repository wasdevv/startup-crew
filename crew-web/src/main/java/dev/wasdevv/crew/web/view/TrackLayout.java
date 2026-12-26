package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.web.view.TrackMap.Line;
import dev.wasdevv.crew.web.view.TrackMap.Stop;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

final class TrackLayout {

    private static final int WIDE_WIDTH = 1200;
    private static final int WIDE_MARGIN = 110;
    private static final int WIDE_MIN_COLUMN = 210;
    private static final int WIDE_ROW = 132;
    private static final int WIDE_TOP = 40;
    private static final int LABEL_HALF_WIDTH = 85;
    private static final int LABEL_CHARACTERS = 20;
    private static final int TALL_WIDTH = 350;
    private static final int TALL_LANE = 30;
    private static final int TALL_ROW = 62;
    private static final int TALL_TOP = 32;
    private static final int TALL_LABEL_CHARACTERS = 28;

    private final Map<String, StationView> stations = new LinkedHashMap<>();
    private final Map<String, Integer> depths = new HashMap<>();
    private final Map<String, Set<String>> ancestors = new HashMap<>();
    private final List<List<Cell>> columns = new ArrayList<>();
    private final List<Track> tracks = new ArrayList<>();

    TrackLayout(List<StationView> views) {
        views.forEach(station -> stations.put(station.id(), station));
        views.forEach(this::measure);
        arrange();
    }

    TrackMap wide() {
        int lanes = columns.stream().mapToInt(List::size).max().orElse(1);
        int gaps = Math.max(1, columns.size() - 1);
        int step = Math.max(WIDE_MIN_COLUMN, (WIDE_WIDTH - 2 * WIDE_MARGIN) / gaps);
        Map<Cell, Point> points = new HashMap<>();
        for (int depth = 0; depth < columns.size(); depth++) {
            List<Cell> column = columns.get(depth);
            for (int index = 0; index < column.size(); index++) {
                double lane = index + (lanes - column.size()) / 2.0;
                points.put(column.get(index),
                        new Point(WIDE_MARGIN + depth * step, WIDE_TOP + (int) Math.round(lane * WIDE_ROW)));
            }
        }
        int free = Math.max(12, step / 2 - LABEL_HALF_WIDTH);
        return map(
                WIDE_MARGIN * 2 + step * (columns.size() - 1),
                WIDE_TOP + lanes * WIDE_ROW - 24,
                points,
                LABEL_CHARACTERS,
                Point::x,
                (from, to) -> horizontal(from, to, free));
    }

    TrackMap tall() {
        int lanes = columns.stream().mapToInt(List::size).max().orElse(1);
        Map<Cell, Point> points = new HashMap<>();
        Map<Integer, Integer> bends = new HashMap<>();
        int row = 0;
        for (int depth = 0; depth < columns.size(); depth++) {
            List<Cell> column = columns.get(depth);
            int first = row;
            bends.put(depth, TALL_TOP + first * TALL_ROW - TALL_ROW / 2);
            for (int index = 0; index < column.size(); index++) {
                Cell cell = column.get(index);
                double lane = index + (lanes - column.size()) / 2.0;
                points.put(cell,
                        new Point(24 + (int) Math.round(lane * TALL_LANE), TALL_TOP + (cell.real() ? row : first) * TALL_ROW));
                row += cell.real() ? 1 : 0;
            }
        }
        Map<Point, Integer> bendAt = new HashMap<>();
        points.forEach((cell, point) -> bendAt.put(point, bends.get(cell.depth())));
        int labelX = 24 + lanes * TALL_LANE;
        return map(TALL_WIDTH, TALL_TOP + row * TALL_ROW - 14, points, TALL_LABEL_CHARACTERS, point -> labelX,
                (from, to) -> vertical(from, to, bendAt.get(to)));
    }

    private TrackMap map(
            int width,
            int height,
            Map<Cell, Point> points,
            int characters,
            ToIntFunction<Point> labelX,
            Connector connector) {
        List<Line> lines = tracks.stream()
                .sorted(Comparator.comparing((Track track) -> track.source().approved()))
                .map(track -> new Line(path(track, points, connector), track.source().color(), track.source().approved()))
                .toList();
        List<Stop> stops = points.entrySet().stream()
                .filter(entry -> entry.getKey().real())
                .sorted(Comparator.comparing(entry -> entry.getKey().depth()))
                .map(entry -> {
                    StationView station = stations.get(entry.getKey().id());
                    Point point = entry.getValue();
                    return new Stop(
                            station, point.x(), point.y(), labelX.applyAsInt(point), wrap(station.name(), characters));
                })
                .toList();
        return new TrackMap(width, height, lines, stops);
    }

    private static String path(Track track, Map<Cell, Point> points, Connector connector) {
        Point start = points.get(track.cells().getFirst());
        StringBuilder path = new StringBuilder("M" + start.x() + " " + start.y());
        for (int index = 1; index < track.cells().size(); index++) {
            path.append(connector.join(points.get(track.cells().get(index - 1)), points.get(track.cells().get(index))));
        }
        return path.toString();
    }

    private static String horizontal(Point from, Point to, int free) {
        int distance = Math.abs(to.y() - from.y());
        if (distance == 0) {
            return " H" + to.x();
        }
        int cut = Math.min(distance / 2, free);
        int direction = Integer.signum(to.y() - from.y());
        int middle = (from.x() + to.x()) / 2;
        return " H" + (middle - cut)
                + " L" + middle + " " + (from.y() + direction * cut)
                + " V" + (to.y() - direction * cut)
                + " L" + (middle + cut) + " " + to.y()
                + " H" + to.x();
    }

    private static String vertical(Point from, Point to, int bend) {
        int distance = Math.abs(to.x() - from.x());
        if (distance == 0) {
            return " V" + to.y();
        }
        int cut = Math.min(distance / 2, 12);
        int direction = Integer.signum(to.x() - from.x());
        return " V" + (bend - cut)
                + " L" + (from.x() + direction * cut) + " " + bend
                + " H" + (to.x() - direction * cut)
                + " L" + to.x() + " " + (bend + cut)
                + " V" + to.y();
    }

    private int measure(StationView station) {
        Integer known = depths.get(station.id());
        if (known != null) {
            return known;
        }
        int depth = 0;
        Set<String> above = new HashSet<>();
        for (String dependency : station.dependsOn()) {
            StationView parent = stations.get(dependency);
            if (parent != null) {
                depth = Math.max(depth, measure(parent) + 1);
                above.add(dependency);
                above.addAll(ancestors.get(dependency));
            }
        }
        depths.put(station.id(), depth);
        ancestors.put(station.id(), above);
        return depth;
    }

    private void arrange() {
        Map<Integer, List<StationView>> byDepth = stations.values().stream()
                .collect(Collectors.groupingBy(station -> depths.get(station.id()), TreeMap::new, Collectors.toList()));
        Map<String, Integer> lastUse = new HashMap<>();
        stations.values().forEach(station -> direct(station)
                .forEach(parent -> lastUse.merge(parent, depths.get(station.id()), Math::max)));
        Map<Cell, Double> center = new HashMap<>();
        byDepth.forEach((depth, group) -> {
            List<Cell> column = new ArrayList<>();
            Map<Cell, Double> wanted = new HashMap<>();
            for (StationView station : group) {
                Cell cell = new Cell(station.id(), depth, true);
                column.add(cell);
                wanted.put(cell, direct(station).stream()
                        .mapToDouble(parent -> center.get(cell(parent, depth - 1)))
                        .average().orElse(0));
            }
            lastUse.forEach((parent, last) -> {
                if (depths.get(parent) < depth && last > depth) {
                    Cell pass = new Cell(parent, depth, false);
                    column.add(pass);
                    wanted.put(pass, center.get(cell(parent, depth - 1)));
                }
            });
            column.sort(Comparator.comparing(wanted::get));
            for (int index = 0; index < column.size(); index++) {
                center.put(column.get(index), index - (column.size() - 1) / 2.0);
            }
            columns.add(column);
        });
        stations.values().forEach(station -> direct(station).stream().sorted().forEach(parent -> {
            List<Cell> cells = new ArrayList<>();
            for (int depth = depths.get(parent); depth < depths.get(station.id()); depth++) {
                cells.add(cell(parent, depth));
            }
            cells.add(new Cell(station.id(), depths.get(station.id()), true));
            tracks.add(new Track(stations.get(parent), cells));
        }));
    }

    private Set<String> direct(StationView station) {
        Set<String> parents = station.dependsOn().stream().filter(stations::containsKey).collect(Collectors.toSet());
        return parents.stream()
                .filter(parent -> parents.stream().noneMatch(other -> ancestors.get(other).contains(parent)))
                .collect(Collectors.toSet());
    }

    private Cell cell(String id, int depth) {
        return new Cell(id, depth, depths.get(id) == depth);
    }

    private static List<String> wrap(String name, int characters) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : name.strip().split("\\s+")) {
            if (!line.isEmpty() && line.length() + word.length() >= characters && lines.isEmpty()) {
                lines.add(line.toString());
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        lines.add(line.length() <= characters ? line.toString() : line.substring(0, characters - 1) + "…");
        return lines;
    }

    private record Cell(String id, int depth, boolean real) {}

    private record Point(int x, int y) {}

    private record Track(StationView source, List<Cell> cells) {}

    private interface Connector {
        String join(Point from, Point to);
    }
}
