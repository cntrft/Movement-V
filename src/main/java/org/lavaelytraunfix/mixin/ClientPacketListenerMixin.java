package org.lavaelytraunfix.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.lavaelytraunfix.ChatCommands;
import org.lavaelytraunfix.CrystalAura;
import org.lavaelytraunfix.GrimModules;
import org.lavaelytraunfix.ModConfig;
import org.lavaelytraunfix.RocketExtender;
import org.lavaelytraunfix.SpeedMine;
import org.lavaelytraunfix.StriderPigFly;
import org.lavaelytraunfix.Surround;
import org.lavaelytraunfix.TacticalTrap;
import org.lavaelytraunfix.core.RotationManager;
import org.lavaelytraunfix.core.SetbackTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Locale;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Unique
    private Vec3 mv$savedMotionVelocity = null;
    @Unique
    private Vec3 mv$savedExplosionVelocity = null;
    @Unique
    private long mv$lastThunderMs = 0L;
    @Unique
    private float mv$noRotateYaw = Float.NaN;
    @Unique
    private float mv$noRotatePitch = Float.NaN;
    @Unique
    private float mv$rotOnlyYaw = Float.NaN;
    @Unique
    private float mv$rotOnlyPitch = Float.NaN;

    @Inject(method = "sendChat", at = @At("HEAD"), cancellable = true)
    private void interceptClientCommands(String message, CallbackInfo ci) {
        if (ChatCommands.handle(message)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleAddEntity", at = @At("RETURN"), require = 0)
    private void onHandleAddEntityReturn(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) {
            CrystalAura.onEntitySpawn(packet);
            RocketExtender.onEntitySpawn(packet);
            TacticalTrap.onEntitySpawn(packet);
        }
    }

    @Inject(method = "handleBlockUpdate", at = @At("RETURN"), require = 0)
    private void onHandleBlockUpdateReturn(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread() && packet != null) {
            BlockPos pos = packet.getPos();
            var state = packet.getBlockState();
            SpeedMine.onBlockUpdate(pos, state);
            Surround.onBlockUpdate(pos, state);
            CrystalAura.onBlockUpdate(pos, state);
        }
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("RETURN"), require = 0)
    private void onHandleChunkBlocksUpdateReturn(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread() && packet != null) {
            Surround.onSectionBlocksUpdate(packet);
            CrystalAura.onSectionBlocksUpdate(packet);
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), require = 0)
    private void beforeHandleMovePlayerNoRotate(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread() && mc.player != null) {
            SetbackTracker.onSetback();
            if (ModConfig.noRotateEnabled) {
                this.mv$noRotateYaw = mc.player.getYRot();
                this.mv$noRotatePitch = mc.player.getXRot();
            } else {
                this.mv$noRotateYaw = Float.NaN;
            }
        } else {
            this.mv$noRotateYaw = Float.NaN;
        }
    }

    @Inject(method = "handleMovePlayer", at = @At("TAIL"), require = 0)
    private void afterHandleMovePlayerNoRotate(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        float serverYaw = Float.NaN;
        float serverPitch = Float.NaN;
        if (player != null) {
            serverYaw = player.getYRot();
            serverPitch = player.getXRot();
            // Синхронизируем RotationManager с углом, который ванильный handleMovePlayer отправил серверу в PosRot
            RotationManager.onSentRotation(serverYaw, serverPitch);
        }
        if (Float.isNaN(this.mv$noRotateYaw)) {
            return;
        }
        float yaw = this.mv$noRotateYaw;
        float pitch = this.mv$noRotatePitch;
        this.mv$noRotateYaw = Float.NaN;
        if (player != null && ModConfig.noRotateEnabled) {
            restoreNoRotateGcdSafe(player, yaw, pitch, serverYaw, serverPitch);
        }
    }

    @Inject(method = "handleMoveVehicle", at = @At("TAIL"), require = 0)
    private void onHandleMoveVehicleTail(ClientboundMoveVehiclePacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) {
            StriderPigFly.onServerVehicleTeleport();
        }
    }

    @Inject(method = "handleRotatePlayer", at = @At("HEAD"), require = 0)
    private void beforeHandleRotatePlayerNoRotate(ClientboundPlayerRotationPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread() && mc.player != null && ModConfig.noRotateEnabled) {
            this.mv$rotOnlyYaw = mc.player.getYRot();
            this.mv$rotOnlyPitch = mc.player.getXRot();
        } else {
            this.mv$rotOnlyYaw = Float.NaN;
        }
    }

    @Inject(method = "handleRotatePlayer", at = @At("TAIL"), require = 0)
    private void afterHandleRotatePlayerNoRotate(ClientboundPlayerRotationPacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        float serverYaw = Float.NaN;
        float serverPitch = Float.NaN;
        if (player != null) {
            serverYaw = player.getYRot();
            serverPitch = player.getXRot();
            RotationManager.onSentRotation(serverYaw, serverPitch);
        }
        if (Float.isNaN(this.mv$rotOnlyYaw)) {
            return;
        }
        float yaw = this.mv$rotOnlyYaw;
        float pitch = this.mv$rotOnlyPitch;
        this.mv$rotOnlyYaw = Float.NaN;
        if (player != null && ModConfig.noRotateEnabled) {
            restoreNoRotateGcdSafe(player, yaw, pitch, serverYaw, serverPitch);
        }
    }

    @Unique
    private static void restoreNoRotateGcdSafe(
            LocalPlayer player, float savedYaw, float savedPitch, float serverYaw, float serverPitch
    ) {
        float clampedPitch = Mth.clamp(savedPitch, -90.0F, 90.0F);
        boolean serverChangedRot = !Float.isNaN(serverYaw)
                && (Math.abs(Mth.wrapDegrees(savedYaw - serverYaw)) > 1.0e-4F
                || Math.abs(clampedPitch - serverPitch) > 1.0e-4F);
        if (!serverChangedRot) {
            // Сервер не менял угол (обычный setback): восстанавливаем точно без 1e-6F, не портим GCD в Grim AimProcessor
            player.setYRot(savedYaw);
            player.setXRot(clampedPitch);
        } else {
            // Сервер принудительно повернул камеру: сдвигаем yaw ровно на 1 шаг GCD, чтобы sendPosition() вернул угол серверу
            float gcd = Math.max(0.05F, RotationManager.getMouseGcd());
            player.setYRot(savedYaw + gcd);
            player.setXRot(clampedPitch);
        }
        player.setOldRot();
    }

    @Inject(method = "handleLevelEvent", at = @At("HEAD"), require = 0)
    private void onGlobalLevelEvent(ClientboundLevelEventPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || !ModConfig.globalEventsEnabled || mc.player == null) {
            return;
        }
        String label = switch (packet.getType()) {
            case 1023 -> "§5Создание Визера";
            case 1028 -> "§dСмерть Эндер-дракона";
            case 1038 -> "§bОткрытие портала в Энд";
            default -> null;
        };
        if (label == null) {
            return;
        }
        BlockPos pos = packet.getPos();
        reportGlobalEvent(mc.player, label, pos.getX(), pos.getY(), pos.getZ());
    }

    @Inject(method = "handleSoundEvent", at = @At("HEAD"), require = 0)
    private void onGlobalSoundEvent(ClientboundSoundPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || !ModConfig.globalEventsEnabled || mc.player == null) {
            return;
        }
        String soundId = String.valueOf(packet.getSound()).toLowerCase(Locale.ROOT);
        if (!soundId.contains("lightning_bolt.thunder")) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.mv$lastThunderMs < 400L) {
            return;
        }
        this.mv$lastThunderMs = now;
        reportGlobalEvent(mc.player, "§e⚡ Удар молнии", (int) Math.floor(packet.getX()), (int) Math.floor(packet.getY()), (int) Math.floor(packet.getZ()));
    }

    @Unique
    private static void reportGlobalEvent(LocalPlayer player, String label, int x, int y, int z) {
        double dx = x - player.getX();
        double dz = z - player.getZ();
        int dist = (int) Math.round(Math.hypot(dx, dz));
        String dir = compassDirection(dx, dz);
        ChatCommands.sendChat(
                "§b[Радар] " + label + " §7| §f" + x + ", " + y + ", " + z
                        + " §7(~" + dist + "м, " + dir + ")"
        );
    }

    @Unique
    private static String compassDirection(double dx, double dz) {
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        if (deg < 0.0) deg += 360.0;
        String[] dirs = {"С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ"};
        int idx = (int) Math.round(deg / 45.0) % 8;
        return dirs[idx];
    }

    @Inject(method = "handleSetEntityMotion", at = @At("HEAD"), cancellable = true)
    private void beforeEntityMotion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || !ModConfig.antiVelocityEnabled) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null || packet.id() != player.getId()) {
            return;
        }
        if (GrimModules.isVelocity2371Active() || GrimModules.isVelocityJumpResetActive()) {
            return;
        }
        if (GrimModules.isVelocityMioGrimActive()) {
            if (GrimModules.tryMioGrimCancelKnockback(player)) {
                ci.cancel();
            }
            return;
        }
        if (GrimModules.isVelocityGrimSkipActive()) {
            if (GrimModules.canGrimSkipVelocity(player)) {
                this.mv$savedMotionVelocity = player.getDeltaMovement();
            }
            return;
        }
        if (ModConfig.velocityPercent < 100) {
            this.mv$savedMotionVelocity = player.getDeltaMovement();
        }
    }

    @Inject(method = "handleSetEntityMotion", at = @At("TAIL"))
    private void afterEntityMotion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        if (this.mv$savedMotionVelocity == null) {
            return;
        }
        Vec3 before = this.mv$savedMotionVelocity;
        this.mv$savedMotionVelocity = null;

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !ModConfig.antiVelocityEnabled) {
            return;
        }
        Vec3 after = player.getDeltaMovement();
        if (after == before) {
            return;
        }
        if (GrimModules.isVelocityGrimSkipActive()) {
            player.setDeltaMovement(Vec3.ZERO);
            GrimModules.grimVelocityFreezeTicks = 2;
            return;
        }
        if (ModConfig.velocityPercent <= 0) {
            player.setDeltaMovement(before);
        } else {
            double factor = ModConfig.velocityPercent / 100.0;
            player.setDeltaMovement(before.add(after.subtract(before).scale(factor)));
        }
    }

    @Inject(method = "handleExplosion", at = @At("HEAD"))
    private void beforeExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || !ModConfig.antiVelocityEnabled || packet == null || packet.playerKnockback().isEmpty()) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        if (GrimModules.isVelocity2371Active() || GrimModules.isVelocityJumpResetActive()) {
            return;
        }
        if (GrimModules.isVelocityMioGrimActive()) {
            if (GrimModules.tryMioGrimCancelKnockback(player)) {
                this.mv$savedExplosionVelocity = player.getDeltaMovement();
            }
            return;
        }
        if (GrimModules.isVelocityGrimSkipActive()) {
            if (GrimModules.canGrimSkipVelocity(player)) {
                this.mv$savedExplosionVelocity = player.getDeltaMovement();
            }
            return;
        }
        if (ModConfig.velocityPercent < 100) {
            this.mv$savedExplosionVelocity = player.getDeltaMovement();
        }
    }

    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void afterExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        if (this.mv$savedExplosionVelocity == null) {
            return;
        }
        Vec3 before = this.mv$savedExplosionVelocity;
        this.mv$savedExplosionVelocity = null;

        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !ModConfig.antiVelocityEnabled) {
            return;
        }
        Vec3 after = player.getDeltaMovement();
        if (after == before) {
            return;
        }
        if (GrimModules.isVelocityMioGrimActive()) {
            player.setDeltaMovement(before);
            return;
        }
        if (GrimModules.isVelocityGrimSkipActive()) {
            player.setDeltaMovement(Vec3.ZERO);
            GrimModules.grimVelocityFreezeTicks = 2;
            return;
        }
        if (ModConfig.velocityPercent <= 0) {
            player.setDeltaMovement(before);
        } else {
            double factor = ModConfig.velocityPercent / 100.0;
            player.setDeltaMovement(before.add(after.subtract(before).scale(factor)));
        }
    }
}
