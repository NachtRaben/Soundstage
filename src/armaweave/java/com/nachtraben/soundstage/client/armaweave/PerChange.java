package com.nachtraben.soundstage.client.armaweave;

import java.util.function.Supplier;

// A page's value, built again only when its source (by identity: the server replaces a changed part whole), the
// language or a count that moves with anything else it shows has changed, rather than on every publish.
public final class PerChange<T> {
    private final Supplier<T> build;
    private Object source;
    private Object language;
    private long count;
    private T value;
    private boolean built;

    public PerChange(Supplier<T> build) {
        this.build = build;
    }

    public T get(Object source, Object language) {
        return get(source, language, 0);
    }

    public T get(Object source, Object language, long count) {
        if (!built || source != this.source || language != this.language || count != this.count) {
            value = build.get();
            built = true;
            this.source = source;
            this.language = language;
            this.count = count;
        }
        return value;
    }
}
