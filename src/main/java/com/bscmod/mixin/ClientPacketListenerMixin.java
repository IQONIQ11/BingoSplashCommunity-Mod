package com.bscmod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.bscmod.HubSwapUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {

    @Inject(
        method = "handleSystemChat",
        at = @At("HEAD")
    )
    private void bscHandleSystemChat(ClientboundSystemChatPacket packet, CallbackInfo ci) {
        if (packet != null && Minecraft.getInstance().isSameThread()) {
            var content = packet.content();
            if (content != null && !packet.overlay()) {
                HubSwapUtils.handleSystemChat(content.getString());
            }
        }
    }

    @Inject(
        method = "handlePlayerInfoUpdate",
        at = @At("TAIL")
    )
    private void bscHandlePlayerInfoUpdate(ClientboundPlayerInfoUpdatePacket packet, CallbackInfo ci) {
        HubSwapUtils.handlePlayerInfoUpdate(packet);
    }
}
