package dev.pitufos.client.modules.misc;

import com.google.gson.JsonObject;
import dev.pitufos.client.config.Profiles;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.HeaderSetting;
import dev.pitufos.client.setting.TextSetting;
import dev.pitufos.client.text.Censor;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/**
 * Hides who and where you are while the text is being drawn. The real text stays untouched, so switching it off
 * brings everything back, chat history included.
 */
public final class StreamerMode extends Module {
    private static final String HIDDEN = "[hidden]";
    private static StreamerMode instance;

    private final HeaderSetting hIdentity = add(new HeaderSetting("Identity"));
    private final BoolSetting hideName = add(new BoolSetting("HidePlayerName", true).desc("In your nametag, the tab list, chat and scoreboard."));
    private final TextSetting replacement = add(new TextSetting("ReplacementName", "Streamer", 32)).desc("Shown instead of your name");
    private final HeaderSetting hPrivacy = add(new HeaderSetting("On-screen information"));
    private final BoolSetting hideCoordinates = add(new BoolSetting("HideCoordinates", true).desc("In chat, F3 and this client's panels."));
    private final BoolSetting hideServer = add(new BoolSetting("HideServerIP", true).desc("In tab, scoreboard, chat and server screens."));
    private final BoolSetting hideItemNames = add(new BoolSetting("HideHeldItemNames", true).desc("Hides the name above the hotbar."));
    private final HeaderSetting hProfiles = add(new HeaderSetting("Profiles"));
    private final BoolSetting autoEnable = add(new BoolSetting("AutoEnableOnProfile", true).desc("Turns on with a profile tagged Streaming."));

    /** On because of the profile's tag: leaving the profile turns it off. */
    private boolean auto;
    /** Switched on by hand in another profile. */
    private boolean carried;

    private Pattern pattern;
    private int patternFlags;
    private String patternAddress, chatState = "";

    public StreamerMode() {
        super("Streamer Mode", "Hides your name, coordinates and server for videos and streams", Category.MISC, "Privacy");
        instance = this;
    }

    // ---- profiles

    /** Call before another profile loads. True if the player switched it on, so it has to stay on. */
    public static boolean leaveProfile() {
        boolean forced = instance.isEnabled() && !instance.auto;
        if (instance.auto) instance.setEnabled(false);
        instance.auto = false;
        return forced;
    }

    public static void enterProfile(boolean forced, String tag) {
        StreamerMode m = instance;
        if (m.isEnabled()) return;
        m.carried = forced;
        m.auto = !forced && m.autoEnable.on() && tag.equalsIgnoreCase(Profiles.STREAMING);
        if (m.auto || m.carried) m.setEnabled(true);
    }

    @Override public void toggle() {
        auto = carried = false;
        super.toggle();
    }

    /** Only a choice made in this profile is saved in it. */
    @Override public void save(JsonObject o) {
        super.save(o);
        if (auto || carried) o.addProperty("enabled", false);
    }

    @Override public void load(JsonObject o) {
        auto = carried = false;
        super.load(o);
    }

    // ---- chat history is laid out once, so it is laid out again when what must be hidden changes

    @Override public void onEnable() { refreshChat(); }
    @Override public void onDisable() { refreshChat(); }
    @Override public void onTick() { if (!chatState().equals(chatState)) refreshChat(); }

    private String chatState() { return isEnabled() + "|" + flags() + "|" + replacement.get() + "|" + Profiles.address(); }

    private void refreshChat() {
        if (mc.level == null) return; // also true while the game is still starting
        chatState = chatState();
        mc.gui.hud.getChat().rescaleChat();
    }

    // ---- hooks

    private static boolean on() { return instance != null && instance.isEnabled(); }
    public static boolean hidesCoordinates() { return on() && instance.hideCoordinates.on(); }
    public static boolean hidesItemNames() { return on() && instance.hideItemNames.on(); }

    /** Formats an address field: dots while hidden, null (unchanged) otherwise. */
    public static FormattedCharSequence maskAddress(String text, int offset) {
        return on() && instance.hideServer.on() ? FormattedCharSequence.forward("*".repeat(text.length()), Style.EMPTY) : null;
    }

    private int flags() { return (hideName.on() ? 1 : 0) | (hideServer.on() ? 2 : 0) | (hideCoordinates.on() ? 4 : 0); }

    /** Null when there is nothing to look for. */
    private Pattern pattern() {
        int flags = flags();
        if (flags == 0) return null;
        if (pattern == null || flags != patternFlags || !Profiles.address().equals(patternAddress)) {
            patternFlags = flags;
            patternAddress = Profiles.address();
            StringBuilder b = new StringBuilder();
            if (hideName.on()) b.append("|(?<me>").append(Censor.name(mc.getUser().getName())).append(')');
            // singleplayer has a folder name here, not an address
            if (hideServer.on()) b.append('|').append(Censor.host(mc.getSingleplayerServer() == null ? patternAddress : ""));
            if (hideCoordinates.on()) b.append('|').append(Censor.COORDS.pattern());
            pattern = Pattern.compile(b.substring(1));
        }
        return pattern;
    }

    private String shown(MatchResult match) {
        return hideName.on() && match.group("me") != null ? replacement.get() : HIDDEN;
    }

    public static Component censor(Component text) {
        if (text == null || !on()) return text;
        Pattern p = instance.pattern();
        return p == null || !p.matcher(text.getString()).find() ? text : Censor.replace(text, p, instance::shown, s -> s);
    }

    public static String censor(String text) {
        Pattern p = on() ? instance.pattern() : null;
        return p == null ? text : p.matcher(text).replaceAll(m -> Matcher.quoteReplacement(instance.shown(m)));
    }

    /** Chat also shows text on hover, and your name in the input box after clicking it. */
    public static Component censorChat(Component text) {
        Pattern p = on() ? instance.pattern() : null;
        return p == null || text == null ? text : Censor.replace(text, p, instance::shown, instance::cleanStyle);
    }

    private Style cleanStyle(Style style) {
        if (style.getHoverEvent() instanceof HoverEvent.ShowText(Component value))
            style = style.withHoverEvent(new HoverEvent.ShowText(censorChat(value)));
        if (!hideName.on()) return style;
        String account = mc.getUser().getName();
        if (style.getHoverEvent() instanceof HoverEvent.ShowEntity(HoverEvent.EntityTooltipInfo entity)
            && entity.uuid.equals(mc.getUser().getProfileId())) style = style.withHoverEvent(null);
        if (style.getInsertion() != null && style.getInsertion().contains(account)) style = style.withInsertion(null);
        if (style.getClickEvent() instanceof ClickEvent.SuggestCommand(String command) && command.contains(account)) style = style.withClickEvent(null);
        return style;
    }
}
