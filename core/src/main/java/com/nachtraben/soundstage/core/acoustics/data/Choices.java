package com.nachtraben.soundstage.core.acoustics.data;

import com.nachtraben.soundstage.core.acoustics.model.Driver;
import com.nachtraben.soundstage.core.acoustics.model.Ground;
import com.nachtraben.soundstage.core.acoustics.model.Hearing;
import com.nachtraben.soundstage.core.acoustics.model.Placement;
import com.nachtraben.soundstage.core.acoustics.model.Propagation;
import com.nachtraben.soundstage.core.acoustics.model.WorldLoss;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// Every key whose value is one of a fixed set of names, and the enum that set is: the loader reads its values through
// this map and the tuning page offers them from it, so the two cannot disagree.
public final class Choices {
    // How a kind's rating was taken: in free field, or on a floor that doubles it.
    public enum Rating { FREE, HALF }

    private static final Map<String, Class<? extends Enum<?>>> KEYS = Map.of(
            "scale.spreading", Propagation.Spreading.class,
            "ground.reach_height", Ground.ReachHeight.class,
            "world.model", WorldLoss.Model.class,
            "hearing.floor", Hearing.Floor.class);
    private static final Map<String, Class<? extends Enum<?>>> KIND_COLUMNS = Map.of(
            "usual", Placement.Usual.class,
            "rating_condition", Rating.class,
            "box", Driver.Box.class);

    private Choices() {
    }

    // The enum a key's value comes from, or null when the key is not a choice. A kind's column is matched by its name.
    public static Class<? extends Enum<?>> of(String key) {
        Class<? extends Enum<?>> own = KEYS.get(key);
        if (own != null || !key.startsWith(AcousticsLoader.KIND_PREFIX)) return own;
        int dot = key.indexOf('.', AcousticsLoader.KIND_PREFIX.length());
        return dot < 0 ? null : KIND_COLUMNS.get(key.substring(dot + 1));
    }

    // The names in the order the enum declares them, empty when the key is not a choice.
    public static List<String> names(String key) {
        Class<? extends Enum<?>> type = of(key);
        List<String> out = new ArrayList<>();
        if (type == null) return out;
        for (Enum<?> e : type.getEnumConstants()) out.add(e.name());
        return out;
    }

    // Every choice key of the model's constants, for a test that holds each to a label.
    public static Iterable<String> constantKeys() {
        return KEYS.keySet();
    }

    // The enum a key is read through; the loader's one way to read a switch.
    @SuppressWarnings("unchecked")
    static <E extends Enum<E>> Class<E> type(String key) {
        Class<? extends Enum<?>> type = of(key);
        if (type == null) throw new IllegalArgumentException(key + " is not a choice");
        return (Class<E>) type;
    }
}
