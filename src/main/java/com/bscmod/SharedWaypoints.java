package com.bscmod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared Crystal Hollows robot-part waypoints.
 *
 * Flow:
 *  1. Every second we work out whether the player is in the Crystal Hollows and which server (lobby) they are on.
 *  2. We remember the last chest the player right-clicked.
 *  3. When that chest's GUI shows one of the six robot parts we send WAYPOINT_ADD to the backend.
 *  4. The backend broadcasts WAYPOINT to everyone; we keep every waypoint we receive, and only show the ones
 *     whose server ID matches the lobby we are currently in.
 *  5. When we enter a Crystal Hollows lobby we send WAYPOINT_REQUEST so we also get waypoints created before we joined.
 */
public final class SharedWaypoints {
    private SharedWaypoints() {}

    public record Waypoint(String serverId, String item, int x, int y, int z, String finder, long expiresAtMs) {
        String key() { return makeKey(serverId, x, y, z); }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("bsc");

    /** The six Automaton parts. Canonical spelling is used on the wire. */
    private static final List<String> PARTS = List.of(
            "Control Switch", "Electron Transmitter", "FTX 3070",
            "Robotron Reflector", "Superlite Motor", "Synthetic Heart");

    private static final long DEFAULT_TTL_MS = 30 * 60 * 1000L;
    private static final long MAX_TTL_S = 60 * 60;
    private static final int MAX_STORED = 200;
    /** The chest GUI must open within this long after we clicked a chest block. */
    private static final long CLICK_WINDOW_MS = 4000;

    // Scoreboard shows "m123A" (mini) / "M45B" (mega); we normalise to "mini123A" / "mega45B".
    // Hypixel shows "m87DJ" in the sidebar and "mini87DJ" in the tab list. The suffix is 1-2 letters.
    private static final Pattern SCOREBOARD_SERVER_ID = Pattern.compile("(?<![A-Za-z0-9])(mini|mega|[mM])(\\d{1,4}[A-Z]{1,2})(?![A-Za-z0-9])");
    private static final Pattern WIRE_SERVER_ID = Pattern.compile("^(mini|mega)\\d{1,4}[A-Z]{1,2}$");

    private static final Map<String, Waypoint> waypoints = new ConcurrentHashMap<>();
    /** Chests this player already opened in the current lobby -> hidden for them. Value = expiry time. */
    private static final Map<String, Long> claimed = new ConcurrentHashMap<>();

    private static volatile String currentServerId = null;
    private static String lastRequestedServerId = null;
    private static int tickCounter = 0;

    private static BlockPos lastChestPos = null;
    private static long lastChestClickMs = 0;
    private static BlockPos activeMenuChest = null;
    private static boolean menuInspected = false;
    private static boolean menuReported = false;

    // ------------------------------------------------------------------
    // Setup
    // ------------------------------------------------------------------

    public static void register() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            // Only the real client-side world (ignores the integrated server's copy of the callback)
            if (level == Minecraft.getInstance().level && currentServerId != null) {
                BlockPos pos = hit.getBlockPos();
                var state = level.getBlockState(pos);
                if (state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST)) {
                    lastChestPos = pos;
                    lastChestClickMs = System.currentTimeMillis();
                }
            }
            return InteractionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(SharedWaypoints::onTick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> onChatMessage(message));
    }

    private static void onTick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            currentServerId = null;
            lastRequestedServerId = null;
            resetMenu();
            return;
        }
        if (!BscConfig.receivePings) return; // "Mod Toggle" switches the whole mod off

        tickCounter++;
        if (tickCounter % 20 == 0) {
            updateServerState(mc);
            purgeExpired();
        }
        if (tickCounter % 4 == 0) {
            scanOpenChest(mc);
        }
        if (tickCounter % 10 == 0) {
            scanKeyGuardians(mc);
        }
    }

    // ------------------------------------------------------------------
    // Where are we? (Crystal Hollows + server ID)
    // ------------------------------------------------------------------

    private static void updateServerState(Minecraft mc) {
        if (!inCrystalHollows(mc)) {
            currentServerId = null;
            lastRequestedServerId = null;
            chatServerId = null;
            reportedGuardians.clear();
            return;
        }

        String id = readServerId(mc);
        if (id == null) id = chatServerId; // fallback: /locraw output seen in chat
        if (id == null) return; // in the Hollows but no lobby ID readable yet -> keep what we had

        currentServerId = id;
        if (BscConfig.showWaypoints && !id.equals(lastRequestedServerId)) {
            lastRequestedServerId = id;
            reportedGuardians.clear();
            send("WAYPOINT_REQUEST|" + id);
        }
    }

    /** Crystal Hollows is split into sub-areas; the sidebar and tab list show those names, not always "Crystal Hollows". */
    private static final List<String> HOLLOWS_AREAS = List.of(
            "crystal hollows", "crystal nucleus", "jungle", "jungle temple", "jungle village",
            "mithril deposits", "mines of divan", "dragon's lair", "goblin holdout", "goblin queen's den",
            "precursor remnants", "lost precursor city", "magma fields", "khazad-dûm", "khazad-dum",
            "fairy grotto");

    private static boolean inCrystalHollows(Minecraft mc) {
        for (String line : sidebarLines(mc)) {
            if (isHollowsArea(line)) return true;
        }
        for (String line : tabLines(mc)) {
            if (isHollowsArea(line)) return true;
        }
        return false;
    }

    private static boolean isHollowsArea(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        for (String area : HOLLOWS_AREAS) {
            if (lower.contains(area)) return true;
        }
        return false;
    }

    /** Every sidebar scoreboard line, prefix and suffix joined, colours removed. */
    private static List<String> sidebarLines(Minecraft mc) {
        List<String> out = new ArrayList<>();
        if (mc.level == null) return out;
        for (PlayerTeam team : mc.level.getScoreboard().getPlayerTeams()) {
            String line = ChatFormatting.stripFormatting(
                    team.getPlayerPrefix().getString() + team.getPlayerSuffix().getString());
            if (line != null && !line.isBlank()) out.add(line.trim());
        }
        return out;
    }

    /** Every tab list entry, colours removed. */
    private static List<String> tabLines(Minecraft mc) {
        List<String> out = new ArrayList<>();
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) return out;
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            String line = ChatFormatting.stripFormatting(display != null ? display.getString() : "");
            if (line != null && !line.isBlank()) out.add(line.trim());
        }
        return out;
    }

    /** Lobby ID from /locraw output in chat: {"server":"mini123A",...}. Only set if the player runs /locraw. */
    private static final Pattern LOCRAW_SERVER = Pattern.compile("\"server\"\\s*:\\s*\"((?:mini|mega)\\d{1,4}[A-Z]{1,2})\"");
    private static volatile String chatServerId = null;

    private static void onChatMessage(Component message) {
        String raw = message.getString();
        Matcher m = LOCRAW_SERVER.matcher(raw);
        if (m.find()) chatServerId = m.group(1);
        handleRewardLine(ChatFormatting.stripFormatting(raw));
    }

    // "LOOT CHEST COLLECTED" reward box in chat. Each line arrives as its own chat message:
    // top bar, header, REWARDS, reward lines, closing bar.
    private static final long REWARD_CLICK_WINDOW_MS = 15000;
    private static boolean rewardBoxOpen = false;
    private static String rewardBoxPart = null;
    private static boolean rewardBoxLockpicked = false;

    private static void handleRewardLine(String rawLine) {
        if (rawLine == null) return;
        String line = rawLine.trim();
        String lower = line.toLowerCase(Locale.ROOT);

        if (lower.equals("loot chest collected")) {
            rewardBoxOpen = true;
            rewardBoxPart = null;
            rewardBoxLockpicked = false;
            return;
        }
        if (!rewardBoxOpen) return;

        if (line.startsWith("▬")) { // closing bar
            rewardBoxOpen = false;
            finishRewardBox();
            return;
        }
        if (lower.contains("lockpick")) rewardBoxLockpicked = true;
        if (rewardBoxPart == null) rewardBoxPart = matchWaypointItem(line);
    }

    private static final List<String> FLAWLESS_GEMS = List.of(
            "Flawless Ruby", "Flawless Amber", "Flawless Jade", "Flawless Amethyst");

    private static final List<String> OTHER_ITEMS = List.of(
            "Prehistoric Egg", "Pickonimbus 2000", "Blue Goblin Egg");

    /** Every find is shared. The Waypoint Targets toggles only control which shared waypoints you see. */
    private static String matchWaypointItem(String line) {
        String part = matchPart(line);
        if (part != null) return part;
        for (String gem : FLAWLESS_GEMS) {
            if (gem.equalsIgnoreCase(line)) return gem;
        }
        for (String item : OTHER_ITEMS) {
            if (item.equalsIgnoreCase(line)) return item;
        }
        return null;
    }

    // Key Guardian is a mob, so it is found by its name tag. Each entity is reported once per lobby.
    private static final Set<Integer> reportedGuardians = ConcurrentHashMap.newKeySet();

    private static void scanKeyGuardians(Minecraft mc) {
        if (currentServerId == null || mc.level == null) return;
        if (!BscConfig.shareWaypoints) return;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!entity.hasCustomName()) continue;
            String name = ChatFormatting.stripFormatting(entity.getName().getString());
            if (name == null || !name.contains("Key Guardian")) continue;
            if (!reportedGuardians.add(entity.getId())) continue;
            reportFind("Key Guardian", entity.blockPosition());
        }
    }

    private static void finishRewardBox() {
        String part = rewardBoxPart;
        if (part == null || rewardBoxLockpicked) return;
        BlockPos pos = lastChestPos;
        if (pos == null || System.currentTimeMillis() - lastChestClickMs > REWARD_CLICK_WINDOW_MS) return;
        Minecraft.getInstance().execute(() -> reportFind(part, pos));
    }

    private static String matchServerId(String line) {
        Matcher m = SCOREBOARD_SERVER_ID.matcher(line);
        if (m.find()) {
            // "M" (uppercase) and "mega" mean mega; "m" and "mini" mean mini.
            String prefix = m.group(1).equals("M") || m.group(1).equalsIgnoreCase("mega") ? "mega" : "mini";
            return prefix + m.group(2);
        }
        return null;
    }

    /** The sidebar's date line ends with the server ID; the tab list is checked too. */
    private static String readServerId(Minecraft mc) {
        for (String line : sidebarLines(mc)) {
            String id = matchServerId(line);
            if (id != null) return id;
        }
        for (String line : tabLines(mc)) {
            String id = matchServerId(line);
            if (id != null) return id;
        }
        return null;
    }

    /** Chat command: /bsc waypoints debug. Shows what the mod currently reads. */
    public static void debugToChat() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        chat("§b§l[BSC] §7Debug: inHollows=" + inCrystalHollows(mc) + " serverId=" + currentServerId
                + " chatServerId=" + chatServerId);
        for (String line : sidebarLines(mc)) chat("§8sidebar: §f" + line);
        for (String line : tabLines(mc)) chat("§8tab: §f" + line);
    }

    // ------------------------------------------------------------------
    // Detecting a robot part in a chest the player just opened
    // ------------------------------------------------------------------

    private static void scanOpenChest(Minecraft mc) {
        if (currentServerId == null || !(mc.player.containerMenu instanceof ChestMenu menu)) {
            resetMenu();
            return;
        }

        if (!menuInspected) {
            menuInspected = true;
            boolean openedFromChestClick = lastChestPos != null
                    && System.currentTimeMillis() - lastChestClickMs <= CLICK_WINDOW_MS;
            // Chest GUIs that did NOT come from clicking a chest block (Auction House, Bazaar...) are ignored.
            if (openedFromChestClick) {
                activeMenuChest = lastChestPos;
                // The player is opening this chest now, so they don't need a waypoint for it any more.
                claimed.put(makeKey(currentServerId, activeMenuChest.getX(), activeMenuChest.getY(), activeMenuChest.getZ()),
                        System.currentTimeMillis() + DEFAULT_TTL_MS);
            }
        }
        if (activeMenuChest == null || menuReported) return;

        // Only the chest's own slots, never the player's inventory part of the menu.
        int chestSlots = menu.getRowCount() * 9;
        for (int i = 0; i < chestSlots; i++) {
            ItemStack stack = menu.getSlot(i).getItem();
            if (stack.isEmpty()) continue;
            String part = matchPart(stack.getHoverName().getString());
            if (part != null) {
                menuReported = true;
                reportFind(part, activeMenuChest);
                return;
            }
        }
    }

    private static void resetMenu() {
        activeMenuChest = null;
        menuInspected = false;
        menuReported = false;
    }

    private static String matchPart(String rawName) {
        String stripped = ChatFormatting.stripFormatting(rawName);
        if (stripped == null) return null;
        String name = stripped.trim().toLowerCase(Locale.ROOT);
        for (String part : PARTS) {
            if (part.toLowerCase(Locale.ROOT).equals(name)) return part;
        }
        return null;
    }

    private static void reportFind(String item, BlockPos pos) {
        if (!BscConfig.shareWaypoints) return;
        String server = currentServerId;
        if (server == null) return;

        String key = makeKey(server, pos.getX(), pos.getY(), pos.getZ());
        Waypoint existing = waypoints.get(key);
        if (existing != null && existing.item().equals(item)) return; // already shared by someone

        Minecraft mc = Minecraft.getInstance();
        String me = sanitizeName(mc.player.getGameProfile().name());
        waypoints.put(key, new Waypoint(server, item, pos.getX(), pos.getY(), pos.getZ(), me,
                System.currentTimeMillis() + DEFAULT_TTL_MS));

        send("WAYPOINT_ADD|" + server + "|" + item + "|" + pos.getX() + "|" + pos.getY() + "|" + pos.getZ() + "|" + me);
        chat("§b§l[BSC] §7Shared §6" + item + " §7with other players in this lobby.");
    }

    // ------------------------------------------------------------------
    // Incoming: WAYPOINT|serverId|item|x|y|z|finder|ttlSeconds
    // ------------------------------------------------------------------

    public static void onWaypointMessage(String[] p) {
        if (!BscConfig.receivePings || !BscConfig.showWaypoints || p.length < 8) return;

        try {
            String server = p[1];
            if (!WIRE_SERVER_ID.matcher(server).matches()) return;
            String item = matchPart(p[2]);
            if (item == null) return;

            int x = Integer.parseInt(p[3]);
            int y = Integer.parseInt(p[4]);
            int z = Integer.parseInt(p[5]);
            long ttlSeconds = Math.min(Long.parseLong(p[7]), MAX_TTL_S);
            if (ttlSeconds <= 0) return;

            Waypoint wp = new Waypoint(server, item, x, y, z, sanitizeName(p[6]),
                    System.currentTimeMillis() + ttlSeconds * 1000);
            Waypoint previous = waypoints.put(wp.key(), wp);
            trimStore();

            boolean forThisLobby = server.equals(currentServerId);
            if (previous == null && forThisLobby && !claimed.containsKey(wp.key())) {
                announce(wp);
            }
        } catch (NumberFormatException ignored) {
            // malformed message -> drop it
        }
    }

    private static void announce(Waypoint wp) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            chat("§b§l[BSC] §e" + wp.finder() + " §7found §6" + wp.item()
                    + " §7in this lobby §8@ §f" + wp.x() + ", " + wp.y() + ", " + wp.z());
            if (BscConfig.playSound) {
                mc.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
            }
        });
    }

    // ------------------------------------------------------------------
    // Queries used by the HUD / commands
    // ------------------------------------------------------------------

    /** Waypoints for the lobby the player is in right now, minus chests they already opened. */
    public static List<Waypoint> visibleWaypoints() {
        String server = currentServerId;
        List<Waypoint> out = new ArrayList<>();
        if (server == null) return out;
        long now = System.currentTimeMillis();
        for (Waypoint wp : waypoints.values()) {
            if (wp.expiresAtMs() <= now) continue;
            if (!wp.serverId().equals(server)) continue;
            if (claimed.containsKey(wp.key())) continue;
            if (!itemShownOnHud(wp.item())) continue;
            out.add(wp);
        }
        return out;
    }

    /** Viewing filter: the Waypoint Targets toggles decide which shared waypoints this player sees. */
    static boolean itemShownOnHud(String item) {
        return switch (item) {
            case "Key Guardian" -> BscConfig.wpKeyGuardian;
            case "Prehistoric Egg" -> BscConfig.wpPrehistoricEgg;
            case "Pickonimbus 2000" -> BscConfig.wpPickonimbus;
            case "Blue Goblin Egg" -> BscConfig.wpBlueGoblinEgg;
            default -> !item.startsWith("Flawless ") || BscConfig.wpFlawlessGem;
        };
    }

    public static void listToChat() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String server = currentServerId;
        if (server == null) {
            chat("§b§l[BSC] §7You are not in a Crystal Hollows lobby.");
            return;
        }
        List<Waypoint> list = visibleWaypoints();
        chat("§b§l[BSC] §7Lobby §f" + server + "§7: §e" + list.size() + " §7shared waypoint(s)");
        for (Waypoint wp : list) {
            double dx = wp.x() + 0.5 - mc.player.getX();
            double dy = wp.y() - mc.player.getY();
            double dz = wp.z() + 0.5 - mc.player.getZ();
            int dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
            chat("§8- §6" + wp.item() + " §8@ §f" + wp.x() + ", " + wp.y() + ", " + wp.z()
                    + " §7(" + dist + "m, by " + wp.finder() + ")");
        }
    }

    public static void clearLocal() {
        waypoints.clear();
        claimed.clear();
        chat("§b§l[BSC] §7Cleared all shared waypoints.");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void purgeExpired() {
        long now = System.currentTimeMillis();
        waypoints.values().removeIf(w -> w.expiresAtMs() <= now);
        claimed.values().removeIf(t -> t <= now);
    }

    private static void trimStore() {
        while (waypoints.size() > MAX_STORED) {
            Waypoint oldest = null;
            for (Waypoint w : waypoints.values()) {
                if (oldest == null || w.expiresAtMs() < oldest.expiresAtMs()) oldest = w;
            }
            if (oldest == null) return;
            waypoints.remove(oldest.key());
        }
    }

    private static String makeKey(String serverId, int x, int y, int z) {
        return serverId + "|" + x + "|" + y + "|" + z;
    }

    /** Names end up in chat; strip everything that isn't a valid Minecraft name character (blocks § injection). */
    private static String sanitizeName(String name) {
        if (name == null) return "?";
        String clean = name.replaceAll("[^A-Za-z0-9_]", "");
        if (clean.isEmpty()) return "?";
        return clean.length() > 16 ? clean.substring(0, 16) : clean;
    }

    private static void chat(String message) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.gui.chatListener().handleSystemMessage(Component.literal(message), false));
    }

    private static void send(String message) {
        try {
            BingoSplashCommunity.Companion.getNetworkHandler().sendMessage(message);
        } catch (RuntimeException e) {
            LOGGER.debug("[BSC] Could not send waypoint message", e);
        }
    }
}
