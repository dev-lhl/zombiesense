package com.zombiesense.mixin;

import com.zombiesense.BreakerZombies;
import com.zombiesense.StackPickup;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 主手吸方块与“会拆僵尸的拾取”：
 * <ul>
 *     <li>{@code Mob#pickUpItem} 之前给同群僵尸一次“同类方块并进主手那一组”的机会，接管了就不再走原版；</li>
 *     <li>26.3 的 {@code Mob.aiStep} 用 {@code getBoundingBox().inflate(getPickupReach())} 圈出拾取范围
 *         （{@code ITEM_PICKUP_REACH} 是整数 {@code Vec3i(1, 0, 1)}）。玩家是 {@code inflate(1.0, 0.5, 1.0)}，
 *         整数 {@code Vec3i} 表达不了 0.5，所以在 {@code aiStep} 里把这处 inflate 直接替换成玩家的范围。</li>
 * </ul>
 * 逻辑判断都在 {@link StackPickup} / {@link BreakerZombies} 里。
 */
@Mixin(Mob.class)
public abstract class MobMixin {

    @Inject(method = "pickUpItem(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/item/ItemEntity;)V", at = @At("HEAD"), cancellable = true)
    private void zombiesense$stackIntoMainHand(ServerLevel level, ItemEntity entity, CallbackInfo ci) {
        if (StackPickup.merge((Mob) (Object) this, level, entity) != StackPickup.VANILLA) {
            ci.cancel();
        }
    }

    /**
     * v0.4.1：会拆僵尸的拾取范围和玩家一样大——{@code Player#aiStep} 用的是
     * {@code getBoundingBox().inflate(1.0, 0.5, 1.0)}。26.3 的 {@code Mob#aiStep} 里只有这一处 {@code AABB.inflate}
     * 调用（就是 looting 段圈拾取范围）；其它僵尸照旧用原来的 {@code inflate(x, y, z)}。
     */
    @Redirect(method = "aiStep()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/AABB;inflate(DDD)Lnet/minecraft/world/phys/AABB;"))
    private AABB zombiesense$playerSizedPickupArea(AABB box, double x, double y, double z) {
        if (BreakerZombies.hasPlayerSizedPickup((Mob) (Object) this)) {
            return box.inflate(1.0, 0.5, 1.0);
        }
        return box.inflate(x, y, z);
    }
}
