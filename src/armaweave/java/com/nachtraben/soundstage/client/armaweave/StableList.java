package com.nachtraben.soundstage.client.armaweave;

import dev.armadeus.armaweave.data.FrozenList;

import java.util.List;

// A list a getter builds on every publish, handed back as the same frozen list while its items are equal: a publish
// passes a frozen list on as it is, where it would walk any other list item by item.
public final class StableList<T> {
    private List<T> last = frozen(List.of());

    public List<T> of(List<T> items) {
        if (!items.equals(last)) last = frozen(items);
        return last;
    }

    // A frozen list holds the items it was given, so it is still a list of T.
    @SuppressWarnings("unchecked")
    public static <T> List<T> frozen(List<T> items) {
        return (List<T>) (List<?>) FrozenList.of(items);
    }
}
