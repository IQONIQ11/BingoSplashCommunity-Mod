package com.bscmod;

import com.bscmod.overlays.HubRequestCopyOverlay;
import net.dungeonhub.promptoverlay.PromptOverlayApi;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a "Request join for Hub #N (megaXXX)" chat line into a ready-to-send ping.
 * IQ's Way: "@human hub 11 kat | mega39C"   May's Way: "@human hub 11 at kat | mega39C"
 * The chat line gets a click event that copies the converted ping to the clipboard.
 */
public final class HubRequestCopy {
    private HubRequestCopy() {}

    private static final Pattern REQUEST = Pattern.compile("Request join for Hub #(\\d+) \\((\\w+)\\)");

    public static void register() {
        ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) -> addCopyClick(message));
    }

    /** Returns the converted ping for the enabled style, or null if the line is not a hub request or no style is on. */
    public static String convert(String line) {
        Matcher m = REQUEST.matcher(line);
        if (!m.find()) return null;
        String hub = m.group(1);
        String server = m.group(2);
        if (BscConfig.mayWay) return "@human hub " + hub + " at kat | " + server;
        if (BscConfig.iqWay) return "@human hub " + hub + " kat | " + server;
        return null;
    }

    private static Component addCopyClick(Component message) {
        if (!BscConfig.splasherMode || (!BscConfig.iqWay && !BscConfig.mayWay)) return message;
        if (message.getStyle().getClickEvent() != null) return message;
        String ping = convert(message.getString());
        if (ping == null) return message;

        // Prompt Overlay (if installed) shows the ping as a key-pressable prompt;
        // the chat click event below stays as the fallback for everyone else.
        if (BscConfig.showHubRequestOverlay) {
            PromptOverlayApi.setOverlay(new HubRequestCopyOverlay(ping));
        }

        Style style = Style.EMPTY
                .withClickEvent(new ClickEvent.CopyToClipboard(ping))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("§7Click to copy §e" + ping)));
        return Component.empty().append(message).setStyle(style);
    }
}
