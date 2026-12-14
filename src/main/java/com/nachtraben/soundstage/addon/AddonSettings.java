package com.nachtraben.soundstage.addon;

import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.api.SettingRow;
import com.nachtraben.soundstage.api.SettingsProvider;
import com.nachtraben.soundstage.config.SettingChecks;
import com.nachtraben.soundstage.config.SettingIds;
import com.nachtraben.soundstage.core.Link;
import com.nachtraben.soundstage.core.PlayerText;
import dev.armadeus.armalib.core.config.SettingsView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.regex.Pattern;

// The lines add-ons put on the Server settings page. Everything an add-on says is clipped and made literal here, and
// every change is checked against its line here, before the add-on sees it.
public final class AddonSettings {

    public static final String PREFIX = SettingIds.id("addon.");
    public static final int MAX_GROUPS = 8;
    public static final int MAX_ROWS = 40;
    public static final int MAX_LIST_ENTRIES = 64;
    public static final int MAX_ENTRY = 512;

    private static final Pattern KEY = Pattern.compile("[a-z0-9_]{1,32}");
    private static final String CHECKING = PlayerText.of("gui.soundstage.server_settings.status.checking").encode();

    private record Group(String addonId, SettingsProvider provider) {}

    // The row as players are told it: nothing an add-on gave is passed on unclipped, and a secret is only "set" or not.
    public record Listed(String path, String addonId, SettingsProvider provider, String key, String group,
                         SettingRow.Kind kind, String title, String help, Object value, String note, int min,
                         int max, List<String> options, int maxLength) {}

    // Add-ons register once for the whole game, so the server's settings live as long as the game does.
    public static final AddonSettings SERVER = new AddonSettings();

    private final List<Group> groups = new CopyOnWriteArrayList<>();
    private final Map<String, String> results = new ConcurrentHashMap<>();
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    AddonSettings() {}

    synchronized void add(String addonId, SettingsProvider provider) {
        long own = groups.stream().filter(group -> group.addonId().equals(addonId)).count();
        if (own >= MAX_GROUPS) {
            Addons.warn(addonId, "settings", "an add-on may add up to " + MAX_GROUPS + " groups of settings");
            return;
        }
        groups.add(new Group(addonId, provider));
    }

    public static boolean isAddonId(String id) {
        return id != null && id.startsWith(PREFIX);
    }

    public static String path(String addonId, String key) {
        return PREFIX + addonId + "." + key;
    }

    // Literal words as the page shows them: no control characters, at most max characters of words.
    public static String words(String text, int max) {
        String clipped = text == null ? "" : text.length() <= max ? text : text.substring(0, max);
        return PlayerText.literal(clipped).encode();
    }

    private static <T> T safe(String addonId, Supplier<T> read) {
        try {
            return read.get();
        } catch (Throwable t) {
            Addons.warn(addonId, "settings", t.toString());
            return null;
        }
    }

    // Read on the server thread, so what the add-ons give must come at once. Each words its lines for the operator.
    public List<Listed> listed(Requester operator) {
        List<Listed> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Group group : groups) {
            String title = safe(group.addonId(), () -> group.provider().title(operator));
            List<SettingRow> rows = safe(group.addonId(), () -> group.provider().rows(operator));
            if (rows == null) continue;
            for (SettingRow row : rows) {
                if (out.size() >= MAX_ROWS) return out;
                Listed listed = row == null ? null : sanitized(group, title, row);
                if (listed != null && seen.add(listed.path())) out.add(listed);
            }
        }
        return out;
    }

    // The line as this operator was shown it, so a change is checked against what they saw.
    public Listed find(String path, Requester operator) {
        for (Listed row : listed(operator)) if (row.path().equals(path)) return row;
        return null;
    }

    // The lines as the operators' page lists them. A secret leaves as "set" or "not set" and nothing else.
    public List<SettingsView.Row> rows(Requester operator) {
        List<SettingsView.Row> out = new ArrayList<>();
        for (Listed row : listed(operator)) out.add(row(row));
        return out;
    }

    SettingsView.Row row(Listed row) {
        SettingsView.Kind kind = switch (row.kind()) {
            case SWITCH -> SettingsView.Kind.SWITCH;
            case NUMBER -> SettingsView.Kind.NUMBER;
            case LIST -> SettingsView.Kind.LIST;
            case SECRET -> SettingsView.Kind.SECRET;
            case BUTTON -> SettingsView.Kind.BUTTON;
            case CHOICE -> SettingsView.Kind.CHOICE;
            case TEXT, ADDRESS -> SettingsView.Kind.TEXT;
        };
        Object value = switch (kind) {
            case SECRET -> null;
            case BUTTON -> "";
            default -> row.value();
        };
        String help = row.help().equals(words("", SettingRow.MAX_HELP)) ? "" : row.help();
        return SettingsView.Row.builder(row.path(), kind).value(value)
                .secretSet(kind == SettingsView.Kind.SECRET && Boolean.TRUE.equals(row.value()))
                .title(row.title(), "").help(help, "").group(row.group(), "").range(row.min(), row.max())
                .choices(row.kind() == SettingRow.Kind.CHOICE || row.kind() == SettingRow.Kind.LIST ? row.options()
                        : List.of())
                .note(noteOf(row)).build();
    }

    private static Listed sanitized(Group group, String title, SettingRow row) {
        if (row.key() == null || !KEY.matcher(row.key()).matches() || row.kind() == null) return null;
        int length = Math.max(1, Math.min(row.maxLength() == 0 ? SettingRow.DEFAULT_LENGTH : row.maxLength(),
                SettingRow.MAX_LENGTH));
        List<String> options = new ArrayList<>();
        for (String option : row.options()) {
            if (option != null && !option.isBlank() && options.size() < SettingRow.MAX_OPTIONS) {
                options.add(clean(option, 100));
            }
        }
        int min = row.min();
        int max = Math.max(row.min(), row.max());
        Object value = switch (row.kind()) {
            case SWITCH -> Boolean.TRUE.equals(row.value());
            case NUMBER -> row.value() instanceof Integer number ? Math.max(min, Math.min(max, number)) : min;
            case SECRET -> row.value() instanceof Boolean set ? set : row.value() != null && !row.value().equals("");
            case BUTTON -> "";
            case LIST -> cleanList(row.value());
            default -> clean(String.valueOf(row.value() == null ? "" : row.value()), length);
        };
        return new Listed(path(group.addonId(), row.key()), group.addonId(), group.provider(), row.key(),
                words(title == null || title.isBlank() ? group.addonId() : title, SettingRow.MAX_TITLE),
                row.kind(), words(row.title(), SettingRow.MAX_TITLE), words(row.help(), SettingRow.MAX_HELP), value,
                words(row.note(), SettingRow.MAX_NOTE), min, max, options, length);
    }

    private static String clean(String text, int max) {
        String clipped = text.length() <= max ? text : text.substring(0, max);
        StringBuilder out = new StringBuilder(clipped.length());
        for (int i = 0; i < clipped.length(); i++) {
            char c = clipped.charAt(i);
            out.append(Character.isISOControl(c) ? ' ' : c);
        }
        return out.toString();
    }

    private static List<String> cleanList(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (out.size() < MAX_LIST_ENTRIES) out.add(clean(String.valueOf(item), MAX_ENTRY));
            }
        }
        return out;
    }

    public record Answer(Object value, String problem) {
        public boolean accepted() {
            return problem == null;
        }
    }

    // The answer to a change: the value to hand the add-on, or what is wrong with it, as a player reads it.
    public static Answer check(Listed row, Object raw) {
        if (raw == null) return refused("no_value");
        return switch (row.kind()) {
            case SWITCH -> raw instanceof Boolean ? accepted(raw) : refused("kind");
            case NUMBER -> numberAnswer(row, raw);
            case TEXT -> raw instanceof String text ? textAnswer(row, text) : refused("kind");
            case ADDRESS -> raw instanceof String text ? addressAnswer(row, text) : refused("kind");
            case CHOICE -> raw instanceof String text ? choiceAnswer(row, text) : refused("kind");
            case LIST -> raw instanceof List<?> list ? listAnswer(row, list) : refused("kind");
            case SECRET -> raw instanceof String text ? secretAnswer(row, text) : refused("kind");
            case BUTTON -> refused("kind");
        };
    }

    private static Answer accepted(Object value) {
        return new Answer(value, null);
    }

    private static Answer refused(String problem, Object... args) {
        return new Answer(null, SettingChecks.problem(problem, args));
    }

    // The page's whole number arrives as a Long once the settings payload has been encoded; the add-on gets an int.
    private static Answer numberAnswer(Listed row, Object raw) {
        if (!(raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte)) {
            return refused("kind");
        }
        long number = ((Number) raw).longValue();
        if (number < row.min() || number > row.max()) return refused("range", row.min(), row.max());
        return accepted((int) number);
    }

    private static boolean hasControl(String text) {
        return text.chars().anyMatch(Character::isISOControl);
    }

    private static Answer textAnswer(Listed row, String text) {
        if (text.length() > row.maxLength()) return refused("too_long", row.maxLength());
        if (hasControl(text)) return refused("control");
        return accepted(text);
    }

    private static Answer secretAnswer(Listed row, String text) {
        if (text.length() > row.maxLength()) return refused("too_long", row.maxLength());
        if (hasControl(text)) return refused("control");
        return accepted(text);
    }

    private static Answer choiceAnswer(Listed row, String text) {
        if (!row.options().contains(text)) return refused("choose", String.join(", ", row.options()));
        return accepted(text);
    }

    // An address an operator types is theirs to choose: the link filters are for what players ask to play.
    private static Answer addressAnswer(Listed row, String raw) {
        Answer text = textAnswer(row, raw);
        if (!text.accepted()) return text;
        String address = raw.strip();
        if (address.isEmpty()) return accepted("");
        // Read as every fetch reads a link (Link), so an address the library would fail on is refused here.
        Link link = Link.parse(address);
        if (link == null || link.hasUserInfo() || !address.regionMatches(true, 0, "http", 0, 4)) {
            return refused("address");
        }
        return accepted(address);
    }

    private static Answer listAnswer(Listed row, List<?> list) {
        if (list.size() > MAX_LIST_ENTRIES) return refused("too_many", MAX_LIST_ENTRIES);
        List<String> entries = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String entry)) return refused("kind");
            if (entry.isBlank()) return refused("entry_empty");
            if (hasControl(entry)) return refused("entry_control");
            if (entry.length() > row.maxLength()) return refused("too_long", row.maxLength());
            if (!row.options().isEmpty() && !row.options().contains(entry)) {
                return refused("choose", String.join(", ", row.options()));
            }
            entries.add(entry);
        }
        return accepted(List.copyOf(entries));
    }

    public record Outcome(boolean applied, String problem) {}

    // Runs on the add-on's own threads, so a slow or broken add-on holds nothing of the server's.
    public CompletableFuture<Outcome> change(Listed row, Object value, Requester operator) {
        return Addons.call(row.addonId(), "settings", () -> {
            String reason = row.provider().change(operator, row.key(), value);
            return CompletableFuture.completedFuture(reason == null ? "" : reason);
        }).thenApply(reason -> {
            if (reason == null) {
                return new Outcome(false, SettingChecks.problem("addon_no_answer"));
            }
            if (!reason.isBlank()) return new Outcome(false, words(reason, SettingRow.MAX_NOTE));
            results.keySet().removeIf(path -> path.startsWith(PREFIX + row.addonId() + "."));
            return new Outcome(true, null);
        });
    }

    // False when this line's button is already running: pressing again waits for the answer.
    public boolean press(Listed row, Requester operator, Runnable done) {
        if (row.kind() != SettingRow.Kind.BUTTON || !running.add(row.path())) return false;
        results.put(row.path(), CHECKING);
        CompletableFuture<String> pressed = Addons.call(row.addonId(), "settings",
                () -> row.provider().press(operator, row.key()));
        pressed.whenComplete((answer, failure) -> {
            results.put(row.path(), answer == null || failure != null
                    ? SettingChecks.problem("addon_no_answer") : words(answer, SettingRow.MAX_NOTE));
            running.remove(row.path());
            done.run();
        });
        return true;
    }

    public String noteOf(Listed row) {
        String result = results.get(row.path());
        return result != null ? result : row.note();
    }

    public boolean pressing(String path) {
        return running.contains(path);
    }
}
