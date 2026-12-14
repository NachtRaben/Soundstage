package com.nachtraben.soundstage.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.nachtraben.soundstage.addon.ReceiverHooks;
import com.nachtraben.soundstage.api.receiver.AddonCommand;
import com.nachtraben.soundstage.api.receiver.CommandContext;
import dev.armadeus.armalib.platform.Operators;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Add-ons' subcommands under /soundstage, mapped onto the game's command tree: a name, then any words as one string.
final class AddonCommands {
    static final int MAX_REPLY = 1000;

    private AddonCommands() {
    }

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        for (ReceiverHooks.Hook<AddonCommand> hook : ReceiverHooks.commands()) {
            AddonCommand command = hook.hook();
            root.then(Commands.literal(command.name())
                    .requires(source -> allowed(source, command.level()))
                    .executes(ctx -> run(ctx.getSource(), hook, ""))
                    .then(Commands.argument("words", StringArgumentType.greedyString())
                            .suggests((ctx, builder) ->
                                    SharedSuggestionProvider.suggest(command.suggestions(), builder))
                            .executes(ctx -> run(ctx.getSource(), hook, StringArgumentType.getString(ctx, "words")))));
        }
    }

    // Whether /soundstage shows at all for a player who is not an operator.
    static boolean anyAllowed(CommandSourceStack source) {
        for (ReceiverHooks.Hook<AddonCommand> hook : ReceiverHooks.commands()) {
            if (allowed(source, hook.hook().level())) return true;
        }
        return false;
    }

    // The console, a command block and a function may run every add-on command; a player needs its level.
    private static boolean allowed(CommandSourceStack source, int level) {
        ServerPlayer player = source.getPlayer();
        return level <= 0 || player == null || Operators.hasLevel(player, level);
    }

    static List<String> words(String typed) {
        List<String> out = new ArrayList<>();
        for (String word : typed.strip().split(" +")) {
            if (!word.isEmpty()) out.add(word);
        }
        return List.copyOf(out);
    }

    private static int run(CommandSourceStack source, ReceiverHooks.Hook<AddonCommand> hook, String typed) {
        ServerPlayer player = source.getPlayer();
        UUID id = player == null ? null : player.getUUID();
        List<String> args = words(typed);
        String name = source.getTextName();
        CommandContext context = new CommandContext() {
            @Override
            public List<String> args() {
                return args;
            }

            @Override
            public UUID player() {
                return id;
            }

            @Override
            public String senderName() {
                return name;
            }

            @Override
            public void reply(String text) {
                if (text == null) return;
                String line = text.length() > MAX_REPLY ? text.substring(0, MAX_REPLY) : text;
                source.getServer().execute(() -> source.sendSystemMessage(Component.literal(line)));
            }
        };
        try {
            hook.hook().handler().run(context);
            return 1;
        } catch (Throwable t) {
            LoggerFactory.getLogger("Soundstage").warn("Add-on {} failed to run /soundstage {}: {}", hook.addonId(),
                    hook.hook().name(), t.toString());
            source.sendFailure(Component.translatable("chat.soundstage.addon_command.failed"));
            return 0;
        }
    }
}
