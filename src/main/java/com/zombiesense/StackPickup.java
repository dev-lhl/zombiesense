package com.zombiesense;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/**
 * 手里吸方块（v0.4.0 主手；v5 起主手、副手都算）：僵尸手里已经拿着一组方块物品时，地上的同类方块继续并进那一组。
 *
 * <p>原版 {@code Mob#pickUpItem} 只走 {@code equipItemIfPossible}：手不空时要过 {@code canReplaceCurrentItem}
 * （比较攻击力 / 附魔 / 耐久，不比较数量），两块泥土之间判不出胜负，于是“捡一个之后再也不捡”。这里在它之前
 * 截下这一种情况：某只手是 {@link BlockItem}、未满一组、地上的与它“同物品同组件”→ 直接 grow / shrink。
 * 主手先看，主手不匹配再看副手。</p>
 *
 * <p>其余情况一律交回原版：两只手都空（原版会捡起第一块进主手）、不是方块、不同物品、已满一组、功能关着。
 * 与原版一致地调用 {@code onItemPickup} / {@code take}（成就判定与客户端收取动画），并和原版一样
 * {@code setPersistenceRequired}——捡过东西的僵尸不会自然消失。</p>
 *
 * <p>“捡得到第一块”由“会拆僵尸”这个身份保证：{@link BreakerZombies#hasPlayerSizedPickup} 的僵尸一律开拾取，
 * 拾取范围和玩家一样，见 {@link ZombieSenseEvents#onEntityJoinLevel} 与 {@code MobMixin}。副手只会在
 * {@link DualWield#fillOffhand} 里被装上正常方块。</p>
 */
public final class StackPickup {

    /** 表示“不接管，按原版走”。 */
    public static final int VANILLA = -1;

    private static final EquipmentSlot[] HANDS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};

    private StackPickup() {
    }

    /** 返回并进手里的数量；{@link #VANILLA} 表示这次不接管。 */
    public static int merge(Mob mob, ServerLevel level, ItemEntity entity) {
        if (!SenseConfig.ENABLED.get() || !SenseConfig.STACK_PICKUP.get()
                || !(mob instanceof Zombie zombie) || !HordeZombies.isHordeZombie(zombie)) {
            return VANILLA;
        }
        ItemStack ground = entity.getItem();
        if (ground.isEmpty() || !(ground.getItem() instanceof BlockItem)) {
            return VANILLA;
        }
        for (EquipmentSlot slot : HANDS) {
            ItemStack held = mob.getItemBySlot(slot);
            if (held.isEmpty() || !(held.getItem() instanceof BlockItem) || held.getCount() >= held.getMaxStackSize()) {
                continue;
            }
            if (!ItemStack.isSameItemSameComponents(held, ground) || !mob.canHoldItem(ground) || !mob.wantsToPickUp(level, ground)) {
                continue;
            }
            int moved = Math.min(ground.getCount(), held.getMaxStackSize() - held.getCount());
            if (moved <= 0) {
                continue;
            }
            held.grow(moved);
            ground.shrink(moved);
            mob.onItemPickup(entity);
            mob.take(entity, moved);
            if (ground.isEmpty()) {
                entity.discard();
            }
            mob.setPersistenceRequired();
            return moved;
        }
        return VANILLA;
    }
}
