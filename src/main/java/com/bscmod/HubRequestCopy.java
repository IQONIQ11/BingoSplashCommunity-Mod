package com.bscmod;

import com.mojang.blaze3d.platform.ClipboardManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.TextAlignment;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2f;

import java.lang.reflect.Field;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a "Request join for Hub #N (megaXXX)" chat line into a ready-to-send ping and copies it to the clipboard.
 * IQ's Way: "@human hub 11 kat | mega39C"   May's Way: "@human hub 11 at kat | mega39C"
 */
public final class HubRequestCopy {
    private HubRequestCopy() {}

    private static final Pattern REQUEST = Pattern.compile("Request join for Hub #(\\d+) \\((\\w+)\\)");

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

    /** Copies the converted ping to the clipboard. Returns true if something was copied. */
    public static boolean copy(String line) {
        String text = convert(line);
        if (text == null) return false;
        new ClipboardManager().setClipboard(Minecraft.getInstance().getWindow(), text);
        return true;
    }

    /** Called on right-click in the chat screen: finds the chat line under the cursor and copies it if it is a hub request. */
    public static void handleRightClick(int mouseX, int mouseY) {
        if (!BscConfig.iqWay && !BscConfig.mayWay) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            ChatComponent chat = mc.gui.hud.getChat();
            HoveredTextFinder finder = new HoveredTextFinder(mc.font, mouseX, mouseY);
            chat.captureClickableText(finder, mc.getWindow().getGuiScaledHeight(), mc.gui.hud.getGuiTicks(), ChatComponent.DisplayMode.FOREGROUND);
            FormattedCharSequence hovered = finder.hoveredText;
            if (hovered == null) return;
            for (GuiMessage.Line line : trimmedMessages(chat)) {
                if (line.content() == hovered) {
                    copy(line.parent().content().getString());
                    return;
                }
            }
        } catch (Exception e) {
            // Never let a chat click break the game.
        }
    }

    /** ChatComponent has no public getter for its visible lines in 26.2, so read the private field. */
    @SuppressWarnings("unchecked")
    private static List<GuiMessage.Line> trimmedMessages(ChatComponent chat) {
        try {
            Field f = ChatComponent.class.getDeclaredField("trimmedMessages");
            f.setAccessible(true);
            return (List<GuiMessage.Line>) f.get(chat);
        } catch (ReflectiveOperationException e) {
            return List.of();
        }
    }

    /** Same hit-test approach as SkyHanni's CopyChat: records the text element under the cursor. */
    private static final class HoveredTextFinder implements ActiveTextCollector {
        private final Font font;
        private final int mouseX;
        private final int mouseY;
        private Parameters defaults = new Parameters(new Matrix3x2f());
        FormattedCharSequence hoveredText;

        HoveredTextFinder(Font font, int mouseX, int mouseY) {
            this.font = font;
            this.mouseX = mouseX;
            this.mouseY = mouseY;
        }

        @Override
        public Parameters defaultParameters() { return defaults; }

        @Override
        public void defaultParameters(Parameters parameters) { defaults = parameters; }

        @Override
        public void accept(TextAlignment alignment, int anchorX, int y, Parameters parameters, FormattedCharSequence text) {
            int leftX = alignment.calculateLeft(anchorX, font, text);
            GuiTextRenderState state = new GuiTextRenderState(font, text, parameters.pose(), leftX, y, -1, 0, true, true, parameters.scissor());
            ActiveTextCollector.findElementUnderCursor(state, mouseX, mouseY, element -> hoveredText = text);
        }

        @Override
        public void acceptScrolling(Component message, int centerX, int left, int right, int top, int bottom, Parameters parameters) {
            defaultScrollingHelper(message, centerX, left, right, top, bottom, font.width(message), 9, parameters);
        }
    }
}
