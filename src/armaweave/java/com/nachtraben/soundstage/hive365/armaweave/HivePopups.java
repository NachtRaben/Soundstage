package com.nachtraben.soundstage.hive365.armaweave;

import com.nachtraben.soundstage.core.hive365.StationPalette;

// The colours of the Hive365 dialogs, from the same tokens as the station's screen.
public final class HivePopups {
    private HivePopups() {
    }

    public static String colours(StationPalette.Tokens t) {
        return StationTvModel.colours(t == null ? StationPalette.HIVE_NIGHT : t);
    }
}
