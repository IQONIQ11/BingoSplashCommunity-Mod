package com.bscmod;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Vector2f;

import java.util.Comparator;
import java.util.List;

/**
 * Small HUD list of the nearest shared waypoints: arrow (relative to where you are looking), name, distance, coords.
 * Position, scale and text colour come from the config and are edited in the HUD editor.
 */
public final class WaypointHud {
    private WaypointHud() {}

    private static final int MAX_ROWS = 5;
    public static final int BASE_WIDTH = 160;
    public static final int BASE_HEIGHT = 11 + 10 * MAX_ROWS;
    // Index 0 = straight ahead, then clockwise in 45 degree steps.
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    public static void register() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("bingosplashcommunity", "shared_waypoints"), (context, _) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.gui.hud.isHidden()) return;
            if (!BscConfig.receivePings || !BscConfig.showWaypoints) return;
            if (BscConfig.waypointHudBingoOnly && !HypixelUtils.getProfileType().equalsIgnoreCase("Bingo")) return;
            if (mc.gui.screen() instanceof BscScreen || mc.gui.screen() instanceof BscHudEditScreen) return;

            List<SharedWaypoints.Waypoint> list = SharedWaypoints.visibleWaypoints();
            if (list.isEmpty()) return;

            double px = mc.player.getX();
            double py = mc.player.getY();
            double pz = mc.player.getZ();
            list.sort(Comparator.comparingDouble(w -> distSq(w, px, py, pz)));

            Font font = mc.font;
            int color = BscConfig.waypointHudColor;
            float scale = BscConfig.waypointHudScale;

            context.pose().pushMatrix();
            context.pose().translateLocal(new Vector2f(BscConfig.waypointHudX, BscConfig.waypointHudY));
            context.pose().scale(scale, scale);

            context.text(font, "§lShared Waypoints", 0, 0, color, true);
            int y = 11;

            for (int i = 0; i < Math.min(MAX_ROWS, list.size()); i++) {
                SharedWaypoints.Waypoint w = list.get(i);
                double dx = w.x() + 0.5 - px;
                double dz = w.z() + 0.5 - pz;
                int dist = (int) Math.round(Math.sqrt(distSq(w, px, py, pz)));

                // Minecraft yaw: 0 = +Z (south), increasing clockwise when seen from above.
                float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float relative = Mth.wrapDegrees(targetYaw - mc.player.getYRot());
                String arrow = ARROWS[Math.floorMod(Math.round(relative / 45f), 8)];

                context.text(font,
                        arrow + " " + w.item() + " §7" + dist + "m §8(" + w.x() + ", " + w.y() + ", " + w.z() + ")",
                        0, y, color, true);
                y += 10;
            }

            context.pose().popMatrix();
        });
    }

    private static double distSq(SharedWaypoints.Waypoint w, double px, double py, double pz) {
        double dx = w.x() + 0.5 - px;
        double dy = w.y() - py;
        double dz = w.z() + 0.5 - pz;
        return dx * dx + dy * dy + dz * dz;
    }
}
