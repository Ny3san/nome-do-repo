package dev.pitufos.client.command;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.Profiles;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

/** {@code /profile}. It runs on the client and is never sent to the server. */
public final class PitufosCommands {
    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(literal("profile")
            .then(literal("create").then(argument("name", StringArgumentType.greedyString()).executes(c ->
                profile(c, "name", Profiles::create, "Created profile %s from the current settings.",
                    "Could not create %s. Use a new name of up to 32 letters, digits, spaces, dots, - or _."))))
            .then(literal("load").then(profileName("name", true).executes(c ->
                profile(c, "name", Profiles::load, "Loaded profile %s.", "There is no profile called %s."))))
            .then(literal("save").executes(c -> say(Profiles.save(Profiles.active())
                ? "Saved profile " + Profiles.active() + "." : "Saving failed, see the log.")))
            .then(literal("list").executes(c -> listProfiles()))
            .then(literal("delete").then(profileName("name", true).executes(c ->
                profile(c, "name", Profiles::delete, "Deleted profile %s.", "Could not delete %s. Default always stays."))))
            .then(literal("rename").then(profileName("old", false).then(argument("new", StringArgumentType.greedyString()).executes(c ->
                profile(c, "new", name -> Profiles.rename(text(c, "old"), name), "Renamed to %s.",
                    "Could not rename to %s. Default keeps its name, and the new one must be free.")))))
            .then(literal("setserver").then(profileName("profile", false).then(argument("address", StringArgumentType.greedyString()).executes(c ->
                profile(c, "profile", name -> Profiles.setServer(name, text(c, "address")), "Profile %s now loads on that server.",
                    "There is no profile called %s.")))))
            .then(literal("settag").then(profileName("profile", false).then(argument("tag", StringArgumentType.greedyString())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(Profiles.tags(), b)).executes(c ->
                    profile(c, "profile", name -> Profiles.setTag(name, text(c, "tag")), "Tagged profile %s.",
                        "There is no profile called %s."))))));
    }

    private static String text(CommandContext<?> c, String argument) { return StringArgumentType.getString(c, argument); }

    private static int say(String message) {
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.literal("[" + PitufosClient.NAME + "] ").withStyle(ChatFormatting.AQUA)
            .append(Component.literal(message).withStyle(ChatFormatting.WHITE)));
        return 1;
    }

    /** Names with spaces or symbols are suggested in quotes unless the argument takes the rest of the line. */
    private static RequiredArgumentBuilder<FabricClientCommandSource, String> profileName(String argument, boolean rest) {
        return argument(argument, rest ? StringArgumentType.greedyString() : StringArgumentType.string()).suggests((c, b) ->
            SharedSuggestionProvider.suggest(Profiles.names().stream().map(n -> rest ? n : StringArgumentType.escapeIfRequired(n)), b));
    }

    private static int profile(CommandContext<FabricClientCommandSource> c, String argument, Predicate<String> action, String done, String failed) {
        String name = text(c, argument).strip();
        boolean ok = action.test(name);
        say((ok ? done : failed).replace("%s", name));
        return ok ? 1 : 0;
    }

    private static int listProfiles() {
        Profiles.refresh();
        for (String name : Profiles.names()) {
            Profiles.Info info = Profiles.info(name);
            say(name + (name.equals(Profiles.active()) ? " (active)" : "")
                + (info.tag().isEmpty() ? "" : " [" + info.tag() + "]") + (info.address().isEmpty() ? "" : " on " + info.address()));
        }
        return 1;
    }

    private PitufosCommands() {}
}
