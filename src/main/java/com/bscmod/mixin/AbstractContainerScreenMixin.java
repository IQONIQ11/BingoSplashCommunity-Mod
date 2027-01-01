package com.bscmod.mixin;

import net.minecraft.client.gui.components.inventory.SlotGroup;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.bscmod.HowToBingoDisplay;
import com.bscmod.InventoryUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.List;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {
    @Final
    @Shadow
    private List<SlotGroup> slotGroups;

    @Inject(method = "extractSlots", at = @At("TAIL"))
    private void extractSlots(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        for(SlotGroup group : slotGroups) {
            for(SlotWidget slotWidget : group.children()) {
                InventoryUtils.highlightSlot(graphics, slotWidget.slot());
            }
        }
    }

    @Inject(method = "extractContents", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V", shift = At.Shift.AFTER))
    private void onInventoryRender(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (Minecraft.getInstance().level != null && Minecraft.getInstance().player != null) {
            Screen currentScreen = Minecraft.getInstance().gui.screen();
            if(currentScreen == null) return;

            if (!(currentScreen instanceof InventoryScreen)) return;

            HowToBingoDisplay.INSTANCE.handleGuideOverview(graphics, graphics.mouseX(), graphics.mouseY());
        }
    }

    @Inject(method = "mouseClicked", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z", shift = At.Shift.AFTER))
    private void onInventoryMouseClick(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> ci) {
        if (Minecraft.getInstance().level != null && Minecraft.getInstance().player != null) {
            Screen currentScreen = Minecraft.getInstance().gui.screen();
            if(currentScreen == null) return;

            if (!(currentScreen instanceof InventoryScreen)) return;

            HowToBingoDisplay.INSTANCE.handleGuideClick(event);
        }
    }
}
