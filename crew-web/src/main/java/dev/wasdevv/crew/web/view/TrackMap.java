package dev.wasdevv.crew.web.view;

import java.util.List;

public record TrackMap(int width, int height, List<Line> lines, List<Stop> stops) {

    public String viewBox() {
        return "0 0 " + width + " " + height;
    }

    public record Line(String path, int color, boolean lit) {}

    public record Stop(StationView station, int x, int y, int labelX, List<String> label) {}
}
