package com.zombiesense.mixin;

import com.zombiesense.BreakerZombies;
import com.zombiesense.DualWield;
import com.zombiesense.StackPickup;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 拾取相关（v5 双持）：
 * <ul>
 *     <li>{@code Mob#pickUpItem} 之前：先给同类方块并进手里那一组的机会（{@link StackPickup}，接管了就不再走原版）；
 *         没接管时，若主手是方块、地上是工具、副手为空，先把主手方块挪到副手再让原版装工具
 *         （{@link DualWield#beforeVanillaPickup}）；</li>
 *     <li>{@code Mob#pickUpItem} 之后：地上还剩正常方块就并进副手（{@link DualWield#fillOffhand}）；</li>
 *     <li>{@code Mob#canHoldItem}：受管僵尸只对正常方块 / 工具放行，杂物一律不捡
 *         （{@link DualWield#restrictHolds}）；</li>
 *     <li>{@code Mob#equipItemIfPossible}：护甲槽装不下时，原版会退而把护甲塞进空主手；受管僵尸的手部只收正常方块 /
 *         工具，所以这里把这条回退拦成“不捡”（v5.0.0-beta.5，护甲仍走原版护甲槽比较换装）；</li>
 *     <li>26.3 的 {@code Mob.aiStep} 用 {@code getBoundingBox().inflate(getPickupReach())} 圈出拾取范围
 *         （{@code ITEM_PICKUP_REACH} 是整数 {@code Vec3i(1, 0, 1)}）。玩家是 {@code inflate(1.0, 0.5, 1.0)}，
 *         整数 {@code Vec3i} 表达不了 0.5，所以在 {@code aiStep} 里把这处 inflate 直接替换成玩家的范围。</li>
 * </ul>
 * 逻辑判断都在 {@link StackPickup} / {@link DualWield} / {@link BreakerZombies} 里。
 */
@Mixin(Mob.class)
public abstract class MobMixin {

    @Shadow
    protected abstract boolean canReplaceCurrentItem(ItemStack newItemStack, ItemStack currentItemStack, EquipmentSlot slot);

    @Inject(method = "pickUpItem(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/item/ItemEntity;)V", at = @At("HEAD"), cancellable = true)
    private void zombiesense$stackIntoHand(ServerLevel level, ItemEntity entity, CallbackInfo ci) {
        Mob mob = (Mob) (Object) this;
        if (StackPickup.merge(mob, level, entity) != StackPickup.VANILLA) {
            ci.cancel();
            return;
        }
        DualWield.beforeVanillaPickup(mob, entity.getItem());
    }

    @Inject(method = "pickUpItem(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/item/ItemEntity;)V", at = @At("RETURN"))
    private void zombiesense$fillOffhand(ServerLevel level, ItemEntity entity, CallbackInfo ci) {
        DualWield.fillOffhand((Mob) (Object) this, level, entity);
    }

    /** v5：受管僵尸的手部只捡正常方块和工具，护甲槽装备放行给原版比较；返回 null 表示不接管（其它生物 / 未启用），按原版。 */
    @Inject(method = "canHoldItem(Lnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
    private void zombiesense$restrictPicks(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        Boolean restricted = DualWield.restrictHolds((Mob) (Object) this, stack);
        if (restricted != null) {
            cir.setReturnValue(restricted);
        }
    }

    /**
     * v5.0.0-beta.5：护甲在护甲槽里按原版比较换装（{@code canHoldItem} 已对护甲槽装备放行）；但如果护甲槽装不下
     * （新护甲更差、绑定诅咒等），原版 {@code equipItemIfPossible} 会改试主手，主手为空时就把护甲塞进主手。
     * 受管僵尸的手部只收正常方块 / 工具，所以这里把这条回退直接取消成“不捡”。判定条件与 {@code equipItemIfPossible}
     * 进回退分支前的检查一致（物品确实能装进它自己的护甲槽，且当前护甲不可替换）；本身属于手部白名单的混合装备
     * （既是护甲槽装备又是工具 / 方块）不拦，仍可按手部规则拿在手里；其它情况原样交给原版。
     */
    @Inject(method = "equipItemIfPossible(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true)
    private void zombiesense$keepArmorOutOfHands(ServerLevel level, ItemStack itemStack, CallbackInfoReturnable<ItemStack> cir) {
        Mob mob = (Mob) (Object) this;
        if (!DualWield.governed(mob) || !DualWield.isArmorForSlot(mob, itemStack)
                || DualWield.isAllowedItem(itemStack)) {
            return;
        }
        EquipmentSlot slot = mob.getEquipmentSlotForItem(itemStack);
        if (!this.canReplaceCurrentItem(itemStack, mob.getItemBySlot(slot), slot)) {
            cir.setReturnValue(ItemStack.EMPTY);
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
