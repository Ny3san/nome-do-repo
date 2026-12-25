package dev.pitufos.client.text;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** Finds coordinates, names and addresses inside chat text. */
public final class Censor {
    /** Not in the middle of a word or number. Servers may put text right after a colour code ("\u00A7a"). */
    private static final String START = "(?:(?<=\u00A7.)|(?<![\\w.,:/-]))";
    private static final String NUMBER = "-?\\d{1,8}(?:\\.\\d{1,5})?", GAP = "(?:\\s*,\\s*|\\s+)";

    /** "-123 64 200", "x: -123, y: 64, z: 200", "[123, 64, -200]"; not "1,234,567", which is one number. Groups x, y, z. */
    public static final Pattern COORDS = Pattern.compile("(?i)" + START + "(?!\\d{1,3}(?:,\\d{3}){2}(?!\\d))"
        + axis("x") + GAP + axis("y") + GAP + axis("z") + "(?![\\w:/]|[.,]\\d)");

    private static String axis(String a) { return "(?:" + a + "\\s*[:=]?\\s*)?(?<" + a + ">" + NUMBER + ")"; }

    public static String name(String account) { return START + letters(account); }

    /** The whole name, also when a scoreboard splits it with colour codes ("Ste\u00A74ve"). */
    public static String letters(String account) {
        return account.chars().mapToObj(c -> Pattern.quote(Character.toString(c))).collect(Collectors.joining("(?:\u00A7.)*")) + "(?!\\w)";
    }

    /** The address with any subdomain and port, and every IPv4 address. */
    public static String host(String address) {
        String ip = "\\d{1,3}(?:\\.\\d{1,3}){3}";
        String host = address.replaceFirst(":\\d+$", "");
        // "mc.example.net" also covers "play.example.net" and the bare domain, but "a.com.br" must not become "com.br"
        String[] parts = host.split("\\.", 2);
        if (parts.length == 2 && parts[1].matches("[^.]{4,}\\..+") && !host.matches(ip)) host = parts[1];
        String known = host.isBlank() ? "" : "|(?:[\\w-]+\\.)*" + Pattern.quote(host);
        return "(?i:(?<![\\w.-])(?:" + ip + known + ")(?::\\d+)?(?![\\w-]))";
    }

    /**
     * Replaces every match, also one split over several styled parts; it takes the style of its first part.
     * {@code style} runs on every part's style.
     */
    public static Component replace(Component text, Pattern pattern, Function<MatchResult, String> with, UnaryOperator<Style> style) {
        String full = text.getString();
        Matcher m = pattern.matcher(full);
        boolean[] found = {m.find()};
        int[] at = {0};
        MutableComponent out = Component.empty();
        text.visit((partStyle, part) -> {
            int i = at[0], end = i + part.length();
            at[0] = end;
            StringBuilder b = new StringBuilder();
            while (found[0] && m.start() < end) {
                // a match that began in an earlier part was already written there
                if (m.start() >= i) b.append(full, i, m.start()).append(with.apply(m));
                i = Math.min(end, m.end());
                if (m.end() > end) break;
                found[0] = m.find();
            }
            b.append(full, i, end);
            if (!b.isEmpty()) out.append(Component.literal(b.toString()).withStyle(style.apply(partStyle)));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    private Censor() {}
}
