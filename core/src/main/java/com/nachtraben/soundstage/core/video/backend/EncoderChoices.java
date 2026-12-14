package com.nachtraben.soundstage.core.video.backend;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Which of the server's encoders its settings switch off, matched by name in any case. Settings never switch one on: a
// list naming a pack's encoder had the decoder process offer it while the pack was missing, and the copy then failed.
public final class EncoderChoices {

    public static final EncoderChoices NONE = of(List.of());

    // What the media module says of an encoder: ready, on with its pack missing, switched off, or failed.
    public enum Engine {
        READY,
        NEEDS_PACK,
        DISABLED,
        FAILED
    }

    private final List<String> names;
    private final Set<String> off;

    private EncoderChoices(List<String> names) {
        this.names = List.copyOf(names);
        Set<String> keys = new HashSet<>();
        for (String name : this.names) keys.add(key(name));
        off = Set.copyOf(keys);
    }

    // The settings' off list, as written.
    public static EncoderChoices of(List<String> names) {
        return new EncoderChoices(names);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    // Whether these choices were made from this off list; another needs the encoders listed afresh.
    public boolean madeFrom(List<String> names) {
        return this.names.equals(names);
    }

    public boolean leavesOn(String id) {
        return off.isEmpty() || !off.contains(key(id));
    }

    // The names to switch off in the media module: each listed id the settings name, as the module spells it, and the
    // names it does not list.
    public Set<String> disabled(Collection<String> ids) {
        Set<String> out = new HashSet<>(off);
        for (String id : ids) {
            if (!leavesOn(id)) out.add(id);
        }
        return Set.copyOf(out);
    }

    // A card encoder with no picture codec, or impossible here, gets no line unless these choices switch it off: the
    // page sends back only the names it shows, so a hidden one switched off would come back on with the next click.
    public boolean listed(String id, boolean card, boolean makesPictures, boolean possible) {
        return !card || makesPictures && possible || !leavesOn(id);
    }

    // An encoder's line on the operators' page: its switch from these choices, its state from the module's.
    public ServerVideoStats.Encoder row(String id, boolean pack, boolean card, String codecs, Engine engine,
                                        String reason) {
        boolean on = leavesOn(id);
        return new ServerVideoStats.Encoder(id, pack, card, codecs, on, state(engine, pack, on), reason);
    }

    // The module holds a pack's encoder off until the operators agree to the pack; one these choices switch off is off.
    private static ServerVideoStats.EncoderState state(Engine engine, boolean pack, boolean on) {
        return switch (engine) {
            case READY -> ServerVideoStats.EncoderState.READY;
            case NEEDS_PACK -> ServerVideoStats.EncoderState.NEEDS_AGREEMENT;
            case DISABLED -> pack && on ? ServerVideoStats.EncoderState.NEEDS_AGREEMENT
                    : ServerVideoStats.EncoderState.SWITCHED_OFF;
            case FAILED -> ServerVideoStats.EncoderState.FAILED;
        };
    }
}
