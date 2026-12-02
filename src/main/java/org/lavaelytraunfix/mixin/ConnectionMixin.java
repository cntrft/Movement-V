package org.lavaelytraunfix.mixin;

import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.timeout.TimeoutException;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.SkipPacketEncoderException;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.RunningOnDifferentThreadException;
import org.lavaelytraunfix.Backtrack;
import org.lavaelytraunfix.GrimModules;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.RocketExtender;
import org.lavaelytraunfix.UtilityModules;
import org.lavaelytraunfix.core.IncomingPacketQueue;
import org.lavaelytraunfix.core.TickManager;
import org.lavaelytraunfix.core.TotemPopManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class ConnectionMixin {

    @Shadow
    private static <T extends PacketListener> void genericsFtw(Packet<T> packet, PacketListener listener) {
    }

    @Inject(method = "genericsFtw", at = @At("HEAD"), cancellable = true, require = 0)
    private static void onReceivePacket(Packet<?> packet, PacketListener listener, CallbackInfo ci) {
        if (IncomingPacketQueue.replaying || packet == null || !(listener instanceof ClientPacketListener)) {
            return;
        }

        if (UtilityModules.onChorusIncoming(packet)) {
            ci.cancel();
            return;
        }

        if (packet instanceof ClientboundSetHeldSlotPacket heldSlotPkt
                && GrimModules.onServerSetHeldSlot(heldSlotPkt)) {
            ci.cancel();
            return;
        }

        // Трекеры TPS и TotemPop (не блокируют и не распаковывают пакеты зря)
        if (packet instanceof ClientboundSetTimePacket timePkt) {
            TickManager.onTimePacket(timePkt);
        } else if (packet instanceof ClientboundEntityEventPacket evtPkt) {
            TotemPopManager.onEntityEventPacket(evtPkt);
        }

        if (!GrimModules.isVelocity2371Active()
                && !ModConfig.backtrackEnabled
                && !RocketExtender.isExtending()
                && !ModConfig.noServerSlotEnabled
                && !UtilityModules.isChorusActiveOrPending()
                && IncomingPacketQueue.isEmpty()) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> sub : bundle.subPackets()) {
                    if (sub instanceof ClientboundSetTimePacket timePkt) {
                        TickManager.onTimePacket(timePkt);
                    } else if (sub instanceof ClientboundEntityEventPacket evtPkt) {
                        TotemPopManager.onEntityEventPacket(evtPkt);
                    }
                }
            }
            return;
        }

        if (packet instanceof ClientboundBundlePacket bundle) {
            ci.cancel();
            for (Packet<?> sub : bundle.subPackets()) {
                try {
                    genericsFtw(sub, listener);
                } catch (RunningOnDifferentThreadException ignored) {
                }
            }
            return;
        }

        // 0. RocketExtender: удержание ClientboundPingPacket при активной ракете
        if (RocketExtender.onIncomingPacket(packet)) {
            ci.cancel();
            return;
        }

        // 1. Velocity Grim-2.3.71 имеет приоритет на входящие пакеты
        if (GrimModules.onVelocity2371Incoming(packet)) {
            ci.cancel();
            return;
        }

        // 2. Backtrack (если Velocity 2.3.71 не держит очередь)
        if (Backtrack.onIncomingPacket(packet)) {
            ci.cancel();
        }
    }

    @Inject(method = "exceptionCaught", at = @At("HEAD"), cancellable = true, require = 0)
    private void preventPacketKick(ChannelHandlerContext ctx, Throwable cause, CallbackInfo ci) {
        if (ModConfig.noPacketKickEnabled
                && !(cause instanceof TimeoutException)
                && !(cause instanceof SkipPacketEncoderException)) {
            ci.cancel();
        }
    }
}
