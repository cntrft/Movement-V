package org.lavaelytraunfix.mixin;

import org.lavaelytraunfix.LavaSpoofState;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerMixin {

    @Shadow
    protected abstract boolean canGlide();

    @Inject(
            method = "tryToStartFallFlying",
            at = @At("HEAD"),
            cancellable = true
    )
    private void lavaElytraPacketSpoof(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof LocalPlayer player)) {
            return;
        }

        if (player.isInLava() && !player.isFallFlying() && this.canGlide()) {
            if (!LavaSpoofState.isActive()) {
                Double safeY = findAirAboveLava(player);
                if (safeY != null) {
                    double x = player.getX();
                    double z = player.getZ();

                    // Держим серверную позицию над лавой 3 тика (~100-150 мс),
                    // чтобы сервер гарантированно сбросил isInLava() на false
                    LavaSpoofState.start(x, safeY, z, 3);
                    player.connection.send(
                            new ServerboundMovePlayerPacket.Pos(x, safeY, z, false, false)
                    );
                }
            }

            // Отменяем мгновенный запуск в этом тике — пакет взлёта отправит LocalPlayerMixin
            cir.setReturnValue(false);
        }
    }

    @Unique
    private static Double findAirAboveLava(LocalPlayer player) {
        Level level = player.level();
        AABB baseBox = player.getBoundingBox();

        // Шаг 0.5 блока до 9.0 вверх (лимит скорости ванильного сервера — 10 блоков/тик)
        for (double dy = 0.5; dy <= 9.0; dy += 0.5) {
            AABB testBox = baseBox.move(0.0, dy, 0.0);

            // Твёрдый потолок на пути — сервер отклонит движение
            if (!level.noCollision(player, testBox)) {
                return null;
            }

            // Нашли воздух полностью вне лавы
            if (!level.containsAnyLiquid(testBox)) {
                return player.getY() + dy;
            }
        }

        return null;
    }
}
