package com.nachtraben.soundstage.api.receiver;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A subcommand an add-on adds under {@code /soundstage}, registered with {@code Registrar.command} during
 * {@code register} on the server side. Soundstage adds it to the game's command tree on every version and loader, so
 * the add-on stays one jar: {@code /soundstage <name> [words...]}, with the words handed over as strings.
 *
 * <ul>
 *   <li>The name is 1 to 32 of {@code a-z 0-9 _ -}, and may not be one of Soundstage's own ({@code oauth},
 *       {@code status}, {@code reload}) or another add-on's; such a command is refused with one log line.</li>
 *   <li>{@link Builder#level(int)} is the operator level a player needs, 0 (everyone) to 4; default
 *       {@link #OPERATORS}. The server console may run every command.</li>
 *   <li>{@link Builder#suggestions(List)} are offered for the first word as it is typed.</li>
 * </ul>
 *
 * <pre>{@code
 * registrar.command(AddonCommand.builder("receivers", context -> context.reply("Hello"))
 *         .suggestions(List.of("on", "off", "status"))
 *         .build());
 * }</pre>
 */
public final class AddonCommand {
    public static final int OPERATORS = 2;
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");

    private final String name;
    private final CommandHandler handler;
    private final int level;
    private final List<String> suggestions;

    private AddonCommand(Builder b) {
        this.name = b.name;
        this.handler = b.handler;
        this.level = b.level;
        this.suggestions = b.suggestions;
    }

    /** Whether a name is 1 to 32 of {@code a-z 0-9 _ -}; it says nothing of whether the name is taken. */
    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    public static Builder builder(String name, CommandHandler handler) {
        return new Builder(name, handler);
    }

    public String name() {
        return name;
    }

    public CommandHandler handler() {
        return handler;
    }

    public int level() {
        return level;
    }

    public List<String> suggestions() {
        return suggestions;
    }

    /** Defaults: level {@link #OPERATORS}, no suggestions. */
    public static final class Builder {
        private final String name;
        private final CommandHandler handler;
        private int level = OPERATORS;
        private List<String> suggestions = List.of();

        private Builder(String name, CommandHandler handler) {
            this.name = Objects.requireNonNullElse(name, "");
            this.handler = Objects.requireNonNull(handler, "handler");
        }

        public Builder level(int level) {
            this.level = Math.max(0, Math.min(4, level));
            return this;
        }

        public Builder suggestions(List<String> suggestions) {
            this.suggestions = suggestions == null ? List.of() : List.copyOf(suggestions);
            return this;
        }

        public AddonCommand build() {
            return new AddonCommand(this);
        }
    }
}
