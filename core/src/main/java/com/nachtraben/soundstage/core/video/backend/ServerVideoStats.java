package com.nachtraben.soundstage.core.video.backend;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// What an operator's Video Decoders panel shows of the server, once a second; every size here is bounded.
// `folder` is the operators' FFmpeg folder, empty for the system's libraries.
public record ServerVideoStats(List<Provider> providers, String folder, List<Row> rows, Strip strip,
                               List<String> notices, Activity activity, List<Encoder> encoders) {

    public static final int MAX_PROVIDERS = 12;
    public static final int MAX_ROWS = 64;
    public static final int MAX_NOTICES = 4;
    public static final int MAX_TEXT = 200;
    public static final int MAX_MESSAGE = 512;
    public static final int MAX_PATH = 194;
    public static final int MAX_WAITING = 12;
    public static final int MAX_ENCODERS = 24;

    public enum Way {
        PASSED_THROUGH,
        PROCESSOR,
        CARD,
        SOUND_ONLY,
        PROVIDER
    }

    public enum State {
        RUNNING,
        WAITING,
        HELD_OUT
    }

    public enum EncoderState {
        READY,
        NEEDS_AGREEMENT,
        SWITCHED_OFF,
        FAILED
    }

    // An encoder of the server's media module: `pack` is the codec pack's, `card` the graphics card's, `on` the
    // server's own switch for its copies, the card's and the processor's alike, `state` what the module says, and why.
    public record Encoder(String id, boolean pack, boolean card, String codecs, boolean on, EncoderState state,
                          String reason) {
        public Encoder {
            id = clip(id, 40);
            codecs = clip(codecs, 60);
            state = state == null ? EncoderState.FAILED : state;
            reason = clip(reason, MAX_TEXT);
        }

        // Whether copies are made with it now.
        public boolean used() {
            return on && state == EncoderState.READY;
        }
    }

    // One line of the server's decoders as the media module lists them: a decoder, or a download (`pack`) with the
    // agreement it was installed under.
    public record Provider(String id, String title, String decodes, String state, boolean on, boolean pack,
                           String agreement) {
        public Provider {
            id = clip(id, 40);
            title = clip(title, MAX_TEXT);
            decodes = clip(decodes, MAX_MESSAGE);
            state = clip(state, MAX_MESSAGE);
            agreement = clip(agreement, MAX_TEXT);
        }
    }

    // `paceTenths` is seconds of picture made per second played, in tenths, and `aheadMillis` how far the copy is
    // ahead of what is playing: the figures the server acts on. `milliCores` is the copy's processor use.
    public record Row(long position, String title, Way way, String encoder, int sourceHeight, int width, int height,
                      int paceTenths, int aheadMillis, int milliCores, int stepLines, State state, String reason) {
        public Row {
            title = clip(title, MAX_TEXT);
            encoder = clip(encoder, 40);
            reason = clip(reason, MAX_TEXT);
        }
    }

    // `load` is the server's own processor use in percent, or -1 when there is no figure.
    public record Strip(int load, int places, int ceiling, String change, boolean settling, boolean resting,
                        int sessions) {
        public Strip {
            change = clip(change, MAX_TEXT);
        }
    }

    public record Pictures(int onProcessor, int onCard, int byAddon, int passedOn, List<Waiting> waiting) {
        public static final Pictures NONE = new Pictures(0, 0, 0, 0, List.of());

        public Pictures {
            waiting = List.copyOf(waiting.size() > MAX_WAITING ? waiting.subList(0, MAX_WAITING) : waiting);
        }

        public static Pictures of(List<Row> rows) {
            int processor = 0, card = 0, addon = 0, passed = 0;
            Map<String, Waiting> waiting = new LinkedHashMap<>();
            for (Row row : rows) {
                if (row.state() != State.RUNNING) {
                    String key = row.state().name() + ':' + row.reason();
                    Waiting was = waiting.get(key);
                    waiting.put(key, new Waiting(row.state(), row.reason(), was == null ? 1 : was.count() + 1));
                    continue;
                }
                switch (row.way()) {
                    case PROCESSOR -> processor++;
                    case CARD -> card++;
                    case PROVIDER -> addon++;
                    case PASSED_THROUGH -> passed++;
                    case SOUND_ONLY -> {
                    }
                }
            }
            return new Pictures(processor, card, addon, passed, new ArrayList<>(waiting.values()));
        }
    }

    public record Waiting(State state, String reason, int count) {
        public Waiting {
            reason = clip(reason, MAX_TEXT);
        }
    }

    public record Sound(int sending, int soundOnly, int surround) {
        public static final Sound NONE = new Sound(0, 0, 0);
    }

    public record Audience(int watching, int hearing) {
        public static final Audience NONE = new Audience(0, 0);
    }

    public record Memory(long relayBytes, long surroundBytes) {
        public static final Memory NONE = new Memory(0, 0);
    }

    public record Activity(int receiversPlaying, Pictures pictures, Sound sound, Audience audience,
                           ServerActivity.Rates sent, Memory memory, ServerActivity.Totals since) {
        public static final Activity NONE = new Activity(0, Pictures.NONE, Sound.NONE, Audience.NONE,
                ServerActivity.Rates.NONE, Memory.NONE, ServerActivity.Totals.NONE);
    }

    public ServerVideoStats {
        providers = List.copyOf(providers.size() > MAX_PROVIDERS ? providers.subList(0, MAX_PROVIDERS) : providers);
        folder = clip(folder, MAX_PATH);
        rows = List.copyOf(rows.size() > MAX_ROWS ? rows.subList(0, MAX_ROWS) : rows);
        notices = List.copyOf(notices.size() > MAX_NOTICES ? notices.subList(0, MAX_NOTICES) : notices);
        if (activity == null) activity = Activity.NONE;
        encoders = encoders == null ? List.of()
                : List.copyOf(encoders.size() > MAX_ENCODERS ? encoders.subList(0, MAX_ENCODERS) : encoders);
    }

    public static String clip(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max);
    }
}
