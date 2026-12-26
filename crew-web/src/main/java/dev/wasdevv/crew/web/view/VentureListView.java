package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.VentureOverview;
import java.util.List;
import java.util.stream.IntStream;

public record VentureListView(List<Item> items, int page, long pages, long total) {

    public static VentureListView of(Page<VentureOverview> page, int agents, Formats formats) {
        long pages = Math.max(1, (page.total() + page.size() - 1) / page.size());
        return new VentureListView(
                page.items().stream().map(overview -> Item.of(overview, agents, formats)).toList(),
                page.number() + 1,
                pages,
                page.total());
    }

    public boolean hasPrevious() {
        return page > 1;
    }

    public boolean hasNext() {
        return page < pages;
    }

    public record Item(
            VentureView venture,
            int approved,
            int agents,
            int active,
            SpendingView spending,
            String createdAt,
            List<Boolean> stops) {

        static Item of(VentureOverview overview, int agents, Formats formats) {
            return new Item(
                    VentureView.of(overview.venture()),
                    overview.approvedAgents(),
                    agents,
                    overview.activeRuns(),
                    SpendingView.of(
                            new Spending(
                                    overview.spent(), overview.spentPartial(), overview.spentIncludesReported()),
                            overview.venture().budget(),
                            formats),
                    formats.dateTime(overview.venture().createdAt()),
                    IntStream.range(0, agents).mapToObj(index -> index < overview.approvedAgents()).toList());
        }
    }
}
