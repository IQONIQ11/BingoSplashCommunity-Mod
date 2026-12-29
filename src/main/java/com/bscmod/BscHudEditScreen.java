package com.bscmod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;
import org.jspecify.annotations.NonNull;

public class BscHudEditScreen extends Screen {
    private final Screen parent;

    // Dragging & Resizing States
    private boolean draggingBingo = false, resizingBingo = false;
    private boolean draggingTimer = false, resizingTimer = false;
    private boolean draggingGuide = false, resizingGuide = false;
    private boolean draggingWaypoint = false, resizingWaypoint = false;
    private double dragOffsetX, dragOffsetY;

    public BscHudEditScreen(Screen parent) {
        super(Component.literal("HUD Editor"));
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        // --- Header Title ---
        String headerTitle = "§b§lHUD EDITOR MODE";
        context.text(this.font, headerTitle, this.width / 2, 10, 0xFFFFFFFF);
        context.fill((this.width + (font.width(headerTitle))) / 2 - 40, 20, (this.width + (font.width(headerTitle))) / 2 + 40, 21, 0xFF55FFFF);

        // --- Render HUD 1: Bingo Card ---
        if (BscConfig.displayBingoCard) {
            renderEditorElement(context, "Bingo Card", BscConfig.bingoHudX, BscConfig.bingoHudY, 130, BscBingoHud.calculateTotalHeight(),
                    BscConfig.bingoHudScale, draggingBingo, resizingBingo, true);
            BscBingoHud.renderCard(context, this.font);
        }

        // --- Render HUD 2: Bingo Timer ---
        if (BscConfig.displayBingoTimer) {
            renderEditorElement(context, "Bingo Timer", BscConfig.timerHudX, BscConfig.timerHudY, 125, 10,
                    BscConfig.timerHudScale, draggingTimer, resizingTimer, true);
            BscBingoHud.renderTimer(context, this.font);
        }

        // --- Render HUD 3: Bingo Guide Display ---
        if(BscConfig.displayBingoGuide && HowToBingoDisplay.INSTANCE.isActive()) {
            renderEditorElement(context, "Bingo Guide", BscConfig.bingoGuideX, BscConfig.bingoGuideY, BscConfig.bingoGuideWidth, HowToBingoDisplay.INSTANCE.calculateTextHeight(this.font),
                    BscConfig.bingoGuideScale, draggingGuide, resizingGuide, false);
            HowToBingoDisplay.INSTANCE.renderGuide(context, this.font);
        }

        // --- Render HUD 4: Shared Waypoints ---
        if (BscConfig.showWaypoints) {
            renderEditorElement(context, "Shared Waypoints", BscConfig.waypointHudX, BscConfig.waypointHudY,
                    WaypointHud.BASE_WIDTH, WaypointHud.BASE_HEIGHT, BscConfig.waypointHudScale, draggingWaypoint, resizingWaypoint, true);
            // Preview of the list, scaled and coloured like the real HUD
            context.pose().pushMatrix();
            context.pose().translateLocal(new Vector2f(BscConfig.waypointHudX, BscConfig.waypointHudY));
            context.pose().scale(BscConfig.waypointHudScale, BscConfig.waypointHudScale);
            context.text(this.font, "§lShared Waypoints", 0, 0, BscConfig.waypointHudColor, true);
            context.text(this.font, "↑ Example item §7120m §8(0, 0, 0)", 0, 11, BscConfig.waypointHudColor, true);
            context.pose().popMatrix();
        }

        // Footer Instructions
        context.centeredText(this.font, "§7Click elements to move §8| §7Drag corners to scale", this.width / 2, this.height - 15, 0xAAAAAA);

        super.extractRenderState(context, mouseX, mouseY, delta);
    }

    private void renderEditorElement(GuiGraphicsExtractor context, String label, int x, int y, int baseW, int baseH, float scale, boolean isDragging, boolean isResizing, boolean renderScale) {
        int sw;
        int sh;

        if(renderScale) {
            sw = (int) (baseW * scale);
            sh = (int) (baseH * scale);
        } else {
            sw = baseW;
            sh = baseH;
        }

        // Guide Box & Border
        context.fill(x - 2, y - 2, x + sw + 2, y + sh + 2, (isDragging || isResizing) ? 0x4455FFFF : 0x22FFFFFF);
        context.outline(x - 3, y - 3, sw + 6, sh + 6, 0xFF55FFFF);

        // Resize Handle
        int handleColor = isResizing ? 0xFFFFFF00 : 0xFFFFFFFF;
        context.fill(x + sw, y + sh, x + sw + 6, y + sh + 6, handleColor);

        // Status Label
        if (isDragging || isResizing) {
            context.text(this.font, "§e" + label + String.format(" (%.1fx)", scale), x, y - 12, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean mouseClicked(@NonNull MouseButtonEvent mouseButtonEvent, boolean bl) {
        // Check Timer First (since it's usually smaller)
        if (BscConfig.displayBingoTimer && checkInput(mouseButtonEvent.x(), mouseButtonEvent.y(), BscConfig.timerHudX, BscConfig.timerHudY, 125, 10, BscConfig.timerHudScale, "timer")) return true;

        // Check Bingo Guide
        if (BscConfig.displayBingoGuide && HowToBingoDisplay.INSTANCE.isActive() && checkInput(mouseButtonEvent.x(), mouseButtonEvent.y(), BscConfig.bingoGuideX, BscConfig.bingoGuideY, BscConfig.bingoGuideWidth, HowToBingoDisplay.INSTANCE.calculateTextHeight(this.font), BscConfig.bingoGuideScale, "guide")) return true;

        // Check Bingo Card
        if (BscConfig.displayBingoCard && checkInput(mouseButtonEvent.x(), mouseButtonEvent.y(), BscConfig.bingoHudX, BscConfig.bingoHudY, 130, BscBingoHud.calculateTotalHeight(), BscConfig.bingoHudScale, "bingo")) return true;

        // Check Shared Waypoints
        if (BscConfig.showWaypoints && checkInput(mouseButtonEvent.x(), mouseButtonEvent.y(), BscConfig.waypointHudX, BscConfig.waypointHudY, WaypointHud.BASE_WIDTH, WaypointHud.BASE_HEIGHT, BscConfig.waypointHudScale, "waypoint")) return true;

        return super.mouseClicked(mouseButtonEvent, bl);
    }

    private boolean checkInput(double mx, double my, int x, int y, int baseW, int baseH, float scale, String type) {
        int sw;
        int sh;

        if(type.equals("guide")) {
            sw = baseW;
            sh = baseH;
        } else {
            sw = (int) (baseW * scale);
            sh = (int) (baseH * scale);
        }

        // Handle
        if (mx >= x + sw && mx <= x + sw + 8 && my >= y + sh && my <= y + sh + 8) {
            switch (type) {
                case "bingo" -> resizingBingo = true;
                case "timer" -> resizingTimer = true;
                case "guide" -> resizingGuide = true;
                case "waypoint" -> resizingWaypoint = true;
            }
            return true;
        }
        // Body
        if (mx >= x && mx <= x + sw && my >= y && my <= y + sh) {
            switch (type) {
                case "bingo" -> draggingBingo = true;
                case "timer" -> draggingTimer = true;
                case "guide" -> draggingGuide = true;
                case "waypoint" -> draggingWaypoint = true;
            }
            dragOffsetX = mx - x;
            dragOffsetY = my - y;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(@NonNull MouseButtonEvent mouseButtonEvent, double deltaX, double deltaY) {
        if (resizingBingo) {
            BscConfig.bingoHudScale = Math.clamp((float) ((mouseButtonEvent.x() - BscConfig.bingoHudX) / 130.0), 0.5f, 3.0f);
        } else if (resizingTimer) {
            BscConfig.timerHudScale = Math.clamp((float) ((mouseButtonEvent.x() - BscConfig.timerHudX) / 100.0), 0.5f, 3.0f);
        } else if(resizingGuide) {
            float scale = Math.clamp((float) ((mouseButtonEvent.x() - BscConfig.bingoGuideX) / 300), 0.5f, 3.0f);

            BscConfig.bingoGuideScale = scale;
            BscConfig.bingoGuideWidth = (int) (300 * scale);
        } else if (resizingWaypoint) {
            BscConfig.waypointHudScale = Math.clamp((float) ((mouseButtonEvent.x() - BscConfig.waypointHudX) / WaypointHud.BASE_WIDTH), 0.5f, 3.0f);
        } else if (draggingBingo) {
            BscConfig.bingoHudX = (int) (mouseButtonEvent.x() - dragOffsetX);
            BscConfig.bingoHudY = (int) (mouseButtonEvent.y() - dragOffsetY);
        } else if (draggingTimer) {
            BscConfig.timerHudX = (int) (mouseButtonEvent.x() - dragOffsetX);
            BscConfig.timerHudY = (int) (mouseButtonEvent.y() - dragOffsetY);
        } else if (draggingGuide) {
            BscConfig.bingoGuideX = (int) (mouseButtonEvent.x() - dragOffsetX);
            BscConfig.bingoGuideY = (int) (mouseButtonEvent.y() - dragOffsetY);
        } else if (draggingWaypoint) {
            BscConfig.waypointHudX = (int) (mouseButtonEvent.x() - dragOffsetX);
            BscConfig.waypointHudY = (int) (mouseButtonEvent.y() - dragOffsetY);
        }
        return true;
    }

    @Override
    public boolean mouseReleased(@NonNull MouseButtonEvent mouseButtonEvent) {
        draggingBingo = resizingBingo = draggingTimer = resizingTimer = draggingGuide = resizingGuide = false;
        draggingWaypoint = resizingWaypoint = false;
        BscConfig.save();
        return super.mouseReleased(mouseButtonEvent);
    }

    @Override
    public boolean keyPressed(KeyEvent keyEvent) {
        if (keyEvent.key() == InputConstants.KEY_ESCAPE) {
            this.minecraft.setScreenAndShow(parent);
            return true;
        }
        return super.keyPressed(keyEvent);
    }
}
