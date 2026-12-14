package com.example.jukebox;

import com.nachtraben.soundstage.api.MediaResolver;
import com.nachtraben.soundstage.api.Registrar;
import com.nachtraben.soundstage.api.Requester;
import com.nachtraben.soundstage.api.Resolved;
import com.nachtraben.soundstage.api.Side;
import com.nachtraben.soundstage.api.SoundstageAddon;
import com.nachtraben.soundstage.api.receiver.AddonCommand;
import com.nachtraben.soundstage.api.receiver.CommandContext;
import com.nachtraben.soundstage.api.receiver.Placement;
import com.nachtraben.soundstage.api.receiver.Receiver;
import com.nachtraben.soundstage.api.receiver.ReceiverKey;
import com.nachtraben.soundstage.api.receiver.ReceiverListener;
import com.nachtraben.soundstage.api.receiver.Receivers;
import com.nachtraben.soundstage.api.receiver.StartCause;
import com.nachtraben.soundstage.api.receiver.Track;
import com.nachtraben.soundstage.api.receiver.Verdict;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public final class JukeboxAddon implements SoundstageAddon {
    private Receivers receivers = Receivers.UNAVAILABLE;
    private volatile boolean quiet;
    private int played;

    @Override
    public String id() {
        return "jukebox";
    }

    @Override
    public String minimumApi() {
        return "1.1.0";
    }

    @Override
    public void register(Registrar registrar, Side side) {
        if (side != Side.SERVER) return;
        receivers = registrar.receivers();
        registrar.resolver(new Songs());
        // Quiet hours hold back what players start; the jukebox's own command still plays.
        registrar.startGate(request -> quiet && request.cause() == StartCause.PLAYER
                ? Verdict.refuse("The jukebox is in quiet hours") : Verdict.allow());
        registrar.receiverListener(new Counter());
        registrar.command(AddonCommand.builder("jukebox", this::run).suggestions(List.of("play", "quiet")).build());
    }

    private void run(CommandContext context) {
        List<String> args = context.args();
        if (args.size() == 2 && args.get(0).equals("quiet")) {
            quiet = args.get(1).equals("on");
            context.reply("Quiet hours are " + (quiet ? "on" : "off"));
            return;
        }
        Receiver receiver = args.size() == 5 && args.get(0).equals("play") ? at(args) : null;
        if (receiver == null) {
            context.reply("Use: jukebox play <x> <y> <z> <link> for a loaded receiver, or jukebox quiet on|off");
            return;
        }
        // The answer comes on the server thread after add returns, so the reply waits for it.
        receiver.add(args.get(4), Placement.NEXT).whenComplete((tracks, failure) -> context.reply(failure != null
                ? "Not added: " + failure.getMessage()
                : "Added " + tracks.size() + " track(s); " + played + " played in this world so far"));
    }

    private Receiver at(List<String> args) {
        try {
            return receivers.at(new ReceiverKey("minecraft:overworld", Integer.parseInt(args.get(1)),
                    Integer.parseInt(args.get(2)), Integer.parseInt(args.get(3))));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // Each world keeps its own count, in the folder Soundstage gives this add-on in that world's save.
    private Path countFile() {
        Path dir = receivers.worldDir();
        return dir == null ? null : dir.resolve("played.txt");
    }

    private final class Counter implements ReceiverListener {
        @Override
        public void serverStarted() {
            Path file = countFile();
            try {
                played = file != null && Files.exists(file) ? Integer.parseInt(Files.readString(file).strip()) : 0;
            } catch (IOException | NumberFormatException e) {
                played = 0;
            }
        }

        @Override
        public void started(Receiver receiver, Track track, StartCause cause) {
            played++;
        }

        @Override
        public void serverStopping() {
            Path file = countFile();
            if (file == null) return;
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, Integer.toString(played));
            } catch (IOException e) {
                System.err.println("The jukebox could not save its count: " + e.getMessage());
            }
        }
    }

    // Turns jukebox:<name> into a file on the jukebox's own web server.
    private static final class Songs implements MediaResolver {
        @Override
        public String prefix() {
            return "jukebox:";
        }

        @Override
        public CompletableFuture<Optional<Resolved>> resolve(String identifier, Requester requester) {
            String name = identifier.substring(prefix().length());
            if (!name.matches("[a-z0-9_-]{1,64}")) return CompletableFuture.completedFuture(Optional.empty());
            return CompletableFuture.completedFuture(Optional.of(Resolved.builder(
                    "https://music.example.com/" + name + ".ogg").title(name.replace('_', ' ')).build()));
        }
    }
}
