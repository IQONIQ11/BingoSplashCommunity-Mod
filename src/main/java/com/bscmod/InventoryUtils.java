package com.bscmod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

public class InventoryUtils {

    /**
     * Highlights the given slot if it contains the currently active Hub ID.
     * Gated by {@link NetworkHandler#activeHubId} and {@link NetworkHandler#lastPingTime}.
     * <p><i>Currently targeted for index 2 in lore, needs to be updated if the tooltip format changes.</i>
     */
    public static void highlightSlot(GuiGraphicsExtractor context, SlotWidget slotWidget) {
        if (NetworkHandler.activeHubId.isEmpty()) return;

        if (System.currentTimeMillis() - NetworkHandler.lastPingTime > 60000) {
            NetworkHandler.activeHubId = "";
            NetworkHandler.activeLobby = "";
            return;
        }

        var mc = Minecraft.getInstance();
        var stack = slotWidget.slot().getItem();
        if (mc.player == null || !isListing(stack)) return;

        var tt = stack.getTooltipLines(TooltipContext.EMPTY, mc.player, TooltipFlag.NORMAL);
        if (!tt.isEmpty() && tt.size() >= 3) {

            // Iterate all if you prefer that but imo very unlikely they update the format
            var target = tt.get(2).getString();
            if (!target.isBlank() && target.contains(NetworkHandler.activeHubId)) {
                context.fill(slotWidget.getX(), slotWidget.getY(), slotWidget.getX() + 16, slotWidget.getY() + 16, 0x8800FFFF);
            }
        }
    }

    private static boolean isListing(ItemStack stack) {
        return stack != null && (stack.is(Items.QUARTZ_BLOCK) || stack.is(Items.DYED_TERRACOTTA.lightBlue()) ||
            stack.is(Items.DYED_TERRACOTTA.red()));
        
    }
}
