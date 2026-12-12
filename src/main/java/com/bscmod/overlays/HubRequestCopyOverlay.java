package com.bscmod.overlays;

import net.dungeonhub.promptoverlay.api.render.AcceptableOverlay;
import net.dungeonhub.promptoverlay.api.render.OneActionOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.NonNull;

import java.awt.Color;

/**
 * Prompt-overlay prompt for a "Request join for Hub #N (megaXXX)" chat line.
 * Accepting copies the ready-made splash ping to the clipboard; the chat line
 * itself also stays click-to-copy as a fallback for players without Prompt Overlay.
 */
public class HubRequestCopyOverlay implements AcceptableOverlay, OneActionOverlay {
    private final String ping;

    public HubRequestCopyOverlay(String ping) {
        this.ping = ping;
    }

    @Override
    public void accept() {
        Minecraft.getInstance().execute(() -> {
            Minecraft mc = Minecraft.getInstance();
            mc.keyboardHandler.setClipboard(ping);
            if (mc.player != null) {
                mc.gui.chatListener().handleSystemMessage(
                        Component.literal("§b§l[BSC] §7Copied §e" + ping + " §7to your clipboard."), false);
            }
        });
    }

    @Override
    public @NonNull String getFirstText() {
        return "[" + acceptKey() + "] Copy ping";
    }

    @Override
    public @NonNull Color getBorderColor() {
        return new Color(0x00AAAA);
    }

    @Override
    public @NonNull Component getMessage() {
        return Component.literal("Hub switch detected - copy the splash ping?");
    }

    @Override
    public @NonNull Component getDescription() {
        return Component.literal(ping);
    }
}
