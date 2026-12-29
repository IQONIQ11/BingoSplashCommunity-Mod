package com.bscmod;

import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent.ShowText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;

/**
 * <h4>Hub Swap Detection</h4>
 * When {@link NetworkHandler} has an active hub ID;
 * <p>1. Listen to chat to determine whether the user attempted to join a hub via the selector.
 * <p>2. Verify the server ID from tab updates to detect hub swaps and warn if an intentional join was rerouted.
 */
public final class HubSwapUtils {
    private HubSwapUtils() {}
    private static final AtomicReference<String> activeAttempt = new AtomicReference<>("");
    private static final Pattern SERVER_ENTRY = Pattern.compile("[a-z]{4}\\d+[A-Z]?");

    /** Extract the Hub Number from chat if a recent ping exists */
    public static void handleSystemChat(String s) {
        if (!BscConfig.warnHubSwap || splashNotActive() ||
            !s.startsWith("Request join for Hub #")) return;

        int numStart = s.indexOf('#') + 1;
        int numEnd = s.indexOf(' ', numStart);
        if (numEnd == -1) numEnd = s.length();

        activeAttempt.set(s.substring(numStart, numEnd));
    }    

    /** Verify server ID from tab update if the user attemped to join a hub via selector */
    public static void handlePlayerInfoUpdate(ClientboundPlayerInfoUpdatePacket packet) {
        if (activeAttempt.get().isBlank() || splashNotActive() || packet == null ||
            !packet.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME)) return;

        var pushed = packet.entries();
        if (pushed.isEmpty()) return;

        // Always the first if the entry has visible data
        var update = pushed.getFirst();
        if (update.displayName() == null) return;

        var sib = update.displayName().getSiblings();
        if (sib == null || sib.isEmpty()) return;

        sib.stream().filter(e -> {
            var style = e.getStyle(); // Server ID is always dark gray
            return style != null && style.getColor() != null && style.getColor().equals(TextColor.DARK_GRAY);
        })
        .findFirst().ifPresent(HubSwapUtils::onNewServer);
    }

    private static void onNewServer(Component info) {
        if (info == null) return;
        var id = info.getString();
        if (!SERVER_ENTRY.matcher(id).matches()) return;

        if (activeAttempt.get().equals(NetworkHandler.activeLobby) && !id.equals(NetworkHandler.activeHubId)) {
            warnUser(id);
        }
        activeAttempt.set(""); // Reset context whether the id was correct or not
    }

    private static void warnUser(String id) {

        var real = NetworkHandler.activeHubId;
        var msg = Component.literal("[BSC] Hub swap detected!")
            .append(Component.literal("\nSplash hub: §a" + real + "§r, your hub: §4" + id))
            .setStyle(Style.EMPTY.withColor(TextColor.RED)
            .withHoverEvent(
                new ShowText(Component.literal(
                    "Verify by comparing " + real + " to 'Server' in tablist or Hub Selector."
                ).withColor(TextColor.GRAY))
            )
        );

        var mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.gui.chatListener().handleSystemMessage(
                msg, false
            );
        }
    }

    private static boolean splashNotActive() {
        return NetworkHandler.activeHubId.isBlank() || NetworkHandler.activeLobby.isBlank();
    }
}
