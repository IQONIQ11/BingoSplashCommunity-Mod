package com.bscmod;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns raw Discord message markup into readable Minecraft text:
 * role and channel mentions, custom emojis, <t:...> timestamps, and simple headings and bold.
 */
public final class DiscordFormat {
    private DiscordFormat() {}

    private static final Pattern TIMESTAMP = Pattern.compile("<t:(\\d+)(?::([tTdDfFR]))?>");
    private static final Pattern EMOJI = Pattern.compile("<a?:(\\w+):\\d+>");
    private static final Pattern CHANNEL = Pattern.compile("<#\\d+>");
    private static final Pattern ROLE = Pattern.compile("<@&\\d+>");
    private static final Pattern HEADING = Pattern.compile("(?m)^#{1,3}\\s*(.+)$");
    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");

    /** Returns the message as it should look in chat. Colour codes reset to white after each piece. */
    public static String clean(String raw) {
        if (raw == null) return "";
        String s = TIMESTAMP.matcher(raw).replaceAll(m -> Matcher.quoteReplacement(timestamp(m.group(1), m.group(2))));
        s = EMOJI.matcher(s).replaceAll(m -> Matcher.quoteReplacement("§e:" + m.group(1) + ":§f"));
        s = CHANNEL.matcher(s).replaceAll(Matcher.quoteReplacement("§b#channel§f"));
        s = ROLE.matcher(s).replaceAll("").trim();
        s = HEADING.matcher(s).replaceAll(m -> Matcher.quoteReplacement("§l§6" + m.group(1).trim() + "§f"));
        s = BOLD.matcher(s).replaceAll(m -> Matcher.quoteReplacement("§l" + m.group(1) + "§r§f"));
        return s;
    }

    private static String timestamp(String epoch, String style) {
        Instant time = Instant.ofEpochSecond(Long.parseLong(epoch));
        ZoneId zone = ZoneId.systemDefault();
        String format = style == null ? "f" : style;
        return "§b" + switch (format) {
            case "t" -> time.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
            case "T" -> time.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT));
            case "d" -> time.atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT));
            case "D" -> time.atZone(zone).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ROOT));
            case "F" -> time.atZone(zone).format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy HH:mm", Locale.ROOT));
            case "R" -> relative(time);
            default -> time.atZone(zone).format(DateTimeFormatter.ofPattern("d MMMM yyyy HH:mm", Locale.ROOT));
        } + "§f";
    }

    /** "in 3 days", "in 2 hours", "5 minutes ago", like Discord's relative timestamps. */
    private static String relative(Instant time) {
        Duration d = Duration.between(Instant.now(), time);
        long secs = Math.abs(d.getSeconds());
        String amount;
        if (secs < 60) return "now";
        else if (secs < 3600) amount = (secs / 60) + " minute" + plural(secs / 60);
        else if (secs < 86400) amount = (secs / 3600) + " hour" + plural(secs / 3600);
        else amount = (secs / 86400) + " day" + plural(secs / 86400);
        return d.isNegative() ? amount + " ago" : "in " + amount;
    }

    private static String plural(long n) {
        return n == 1 ? "" : "s";
    }
}
