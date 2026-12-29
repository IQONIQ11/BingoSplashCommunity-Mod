package com.bscmod.mixin;

import org.spongepowered.asm.mixin.Mixin;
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
import net.minecraft.world.inventory.Slot;

@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin {

    @Inject(method = "extractSlot", at = @At("TAIL"))
    private void extractSlot(GuiGraphicsExtractor guiGraphics, Slot slot, int i, int j, CallbackInfo ci) {
        InventoryUtils.highlightSlot(guiGraphics, slot);
    }

    @Inject(method = "extractContents", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", shift = At.Shift.AFTER))
    private void onInventoryRender(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
        if (Minecraft.getInstance().level != null && Minecraft.getInstance().player != null) {
            Screen currentScreen = Minecraft.getInstance().gui.screen();
            if(currentScreen == null) return;

            if (!(currentScreen instanceof InventoryScreen)) return;

            HowToBingoDisplay.INSTANCE.handleGuideOverview(context, mouseX, mouseY);
        }
    }

    @Inject(method = "mouseClicked", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z", shift = At.Shift.AFTER))
    private void onInventoryMouseClick(MouseButtonEvent mouseButtonEvent, boolean bl, CallbackInfoReturnable<Boolean> ci) {
        if (Minecraft.getInstance().level != null && Minecraft.getInstance().player != null) {
            Screen currentScreen = Minecraft.getInstance().gui.screen();
            if(currentScreen == null) return;

            if (!(currentScreen instanceof InventoryScreen)) return;

            HowToBingoDisplay.INSTANCE.handleGuideClick(mouseButtonEvent);
        }
    }
}
