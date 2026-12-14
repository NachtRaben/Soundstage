package com.nachtraben.soundstage.core.acoustics.model;

import java.util.List;
import java.util.Map;

// Each kind's reflex ports and passive radiators, from its drawn block model; its acoustic values are data.
public final class KindOutlets {
    private static final Map<String, List<Outlet>> BY_KIND = Map.ofEntries(
            Map.entry("mini", List.of(Outlet.sideRadiatorRectPx(Outlet.Face.LEFT, 2.20, 2.20, 3.84),
                    Outlet.sideRadiatorRectPx(Outlet.Face.RIGHT, 2.20, 2.20, 3.84))),
            Map.entry("studio", List.of(Outlet.frontSlotPx(8.4, 1.05, 4.95))),
            Map.entry("sat", List.of(Outlet.rearPortPx(0.95, 13.5))),
            Map.entry("centre", List.of(Outlet.rearPortPx(1.15, 13.6))),
            Map.entry("main", List.of(Outlet.rearPortPx(1.40, 13.8))),
            Map.entry("party", List.of(Outlet.rearPortPx(1.45, 14.0))),
            Map.entry("tower", List.of(Outlet.rearPortPx(1.65, 14.2))),
            Map.entry("heritage", List.of(Outlet.frontSlotPx(2.0, 1.15, 3.80), Outlet.frontSlotPx(2.0, 1.15, 3.80))),
            Map.entry("compact", List.of(Outlet.sideRadiatorCirclePx(Outlet.Face.LEFT, 3.35, 2.4))),
            Map.entry("home12", List.of(Outlet.rearPortPx(1.28, 15.50), Outlet.rearPortPx(1.28, 15.50))),
            Map.entry("wedge", List.of(Outlet.rearPortPx(1.20, 12.2))),
            Map.entry("stagesub", List.of(Outlet.frontSlotPx(13.6, 1.85, 2.30))),
            Map.entry("top15", List.of(Outlet.frontSlotPx(1.65, 1.10, 3.65), Outlet.frontSlotPx(1.65, 1.10, 3.65))),
            Map.entry("cardsub", List.of(Outlet.frontSlotPx(1.25, 12.2, 2.30), Outlet.frontSlotPx(1.25, 12.2, 2.30),
                    Outlet.rearPortPx(0.90, 14.8), Outlet.rearPortPx(0.90, 14.8))));

    private KindOutlets() {
    }

    // Looked up by id while the kind table loads; a kind with no drawn outlets has none.
    public static List<Outlet> of(String id) {
        return BY_KIND.getOrDefault(id, List.of());
    }

    public static boolean known(String id) {
        return BY_KIND.containsKey(id);
    }

    public static Iterable<String> ids() {
        return BY_KIND.keySet();
    }
}
