package com.bscmod;

import com.bscmod.mixin.BossHealthOverlayAccessor;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells the backend which Dwarven Mines event is running in the player's lobby.
 *
 * Hypixel shows the running event in a boss bar for its whole duration, so this also works when the player joins
 * halfway through. Every player in every lobby reports what they see; the backend decides whether the event was
 * already pinged. That is why the time left is sent along: it is what lets the backend tell "the same Goblin Raid in a
 * lobby that runs a bit behind" apart from "the next Goblin Raid".
 */
public final class MiningEventReporter {
    private MiningEventReporter() {}

    record RunningEvent(String name, int secondsLeft) {}

    /** Boss bar spelling -> name used on the wire. Has to match EVENTS in the backend's miningEvents.js. */
    private static final Map<String, String> EVENTS = Map.of(
            "GOBLIN RAID", "Goblin Raid",
            "RAFFLE", "Raffle",
            "MITHRIL GOURMAND", "Mithril Gourmand");

    // "PASSIVE EVENT GOBLIN RAID RUNNING FOR 04:32"
    // "EVENT RAFFLE ACTIVE IN FAR RESERVE for 01:03"
    private static final Pattern EVENT_BAR = Pattern.compile(
            "EVENT\\s+(.+?)\\s+(?:RUNNING|ACTIVE\\s+IN\\s+.+?)\\s+FOR\\s+(\\d{1,2}):(\\d{2})", Pattern.CASE_INSENSITIVE);

    /** Repeated while the event runs, so a report lost to a reconnect or a backend restart is made up for. */
    private static final long RESEND_INTERVAL_MS = 60_000;

    private static int tickCounter = 0;
    private static ClientLevel lastLevel = null;
    private static RunningEvent lastSeen = null;
    private static String lastSentName = null;
    private static long lastSentMs = 0;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(MiningEventReporter::onTick);
    }

    private static void onTick(Minecraft mc) {
        if (++tickCounter % 20 != 0) return;

        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            lastSeen = null;
        }
        if (mc.player == null || mc.level == null) return;
        if (!BscConfig.receivePings || !BscConfig.shareEvents) return;

        RunningEvent previous = lastSeen;
        RunningEvent current = readBossBar(mc);
        lastSeen = current;
        if (current == null || previous == null) return;

        // The previous lobby's boss bar can stay on screen after a lobby swap. Only a bar that counts down is live.
        if (!current.name().equals(previous.name()) || current.secondsLeft() == previous.secondsLeft()) return;

        long now = System.currentTimeMillis();
        if (current.name().equals(lastSentName) && now - lastSentMs < RESEND_INTERVAL_MS) return;
        if (isAlphaNetwork(mc) || !inDwarvenMines(mc)) return;

        String serverId = SharedWaypoints.readServerId(mc);
        if (serverId == null) return;

        lastSentName = current.name();
        lastSentMs = now;
        SharedWaypoints.send("MINING_EVENT|" + serverId + "|" + current.name() + "|" + current.secondsLeft());
    }

    private static RunningEvent readBossBar(Minecraft mc) {
        var bars = ((BossHealthOverlayAccessor) mc.gui.hud.getBossOverlay()).bsc$getEvents();
        for (LerpingBossEvent bar : bars.values()) {
            RunningEvent event = parse(ChatFormatting.stripFormatting(bar.getName().getString()));
            if (event != null) return event;
        }
        return null;
    }

    static RunningEvent parse(String text) {
        if (text == null) return null;
        Matcher m = EVENT_BAR.matcher(text);
        if (!m.find()) return null;
        String name = EVENTS.get(m.group(1).toUpperCase(Locale.ROOT));
        if (name == null) return null; // an event we don't ping, e.g. 2x Powder
        return new RunningEvent(name, Integer.parseInt(m.group(2)) * 60 + Integer.parseInt(m.group(3)));
    }

    /** Glacite Mineshafts are separate lobbies with their own events, so the area in the tab list is checked. */
    private static boolean inDwarvenMines(Minecraft mc) {
        for (String line : SharedWaypoints.tabLines(mc)) {
            if (line.startsWith("Area:")) return line.contains("Dwarven Mines");
        }
        return true; // no area in the tab list; these events only exist in the Dwarven Mines anyway
    }

    /** Hypixel's test network runs its own events. */
    private static boolean isAlphaNetwork(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        return server != null && server.ip.toLowerCase(Locale.ROOT).contains("alpha.hypixel");
    }
}
