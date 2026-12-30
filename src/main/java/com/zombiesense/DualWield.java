package com.zombiesense;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.FallingBlock;
import org.jspecify.annotations.Nullable;

/**
 * v5 双持：受管僵尸主手 + 副手都会拿东西，享有正常堆叠上限；<b>手部只吸正常方块和工具</b>，杂物一律不捡；
 * <b>副手只存正常方块</b>，僵尸搭路时会用副手的方块。
 *
 * <p>v5.0.0-beta.5：手部白名单只管<b>手</b>。能装进护甲槽的装备（护甲 / 鞘翅等，按原版
 * {@code getEquipmentSlotForItem} + {@code isEquippableInSlot} 判定，见 {@link #isArmorForSlot}）在
 * {@code canHoldItem} 里放行，让原版 {@code equipItemIfPossible} 走正常的护甲比较（护甲值 → 韧性 → 附魔数量
 * → 耐久 → 自定义名称）；否则下界合金这类护甲会在 {@code wantsToPickUp} 第一步就被挡掉，护甲比较根本走不到。
 * 原版在“护甲槽装不下”时会把护甲退而塞进空主手的分支，由 {@code MobMixin} 对受管僵尸拦掉，所以护甲不会因此进手。</p>
 *
 * <p>原版 {@code Mob#equipItemIfPossible} 只会装到“护甲槽或主手”，永远不会装副手，而且主手为空时什么都捡。
 * 这里补三件事，全部在 {@code MobMixin} 里挂到 {@code pickUpItem} / {@code canHoldItem}：</p>
 * <ol>
 *     <li>{@link #restrictHolds}：受管僵尸的手部 {@code canHoldItem} 只对“正常方块 / 工具”放行；
 *         能装进护甲槽的装备另外放行给原版比较（见 {@link #isArmorForSlot}）；</li>
 *     <li>{@link #beforeVanillaPickup}：主手是正常方块、地上是工具时，先把主手方块整组挪到副手，再让原版把工具装进主手
 *         （否则原版换武器会把那组方块直接吞掉）；</li>
 *     <li>{@link #fillOffhand}：原版捡完后地上还有，且是正常方块，就并进副手（空则装上，同类则补到一组上限）。</li>
 * </ol>
 *
 * <p>“正常方块”的判定见 {@link #isNormalBlockItem}：复用原版刷怪用的 {@code isCollisionShapeFullBlock()}
 * （26.3 {@code NaturalSpawner#isValidEmptySpawnBlock} 第 335 行），并排除重力方块和方块实体。</p>
 */
public final class DualWield {

    /** 表示“不接管，按原版走”。 */
    public static final int VANILLA = -1;

    private DualWield() {
    }

    // ------------------------------------------------------------------
    // 物品分类
    // ------------------------------------------------------------------

    /**
     * 正常方块：放下后是完整一格（与原版“生物不在不完整方块上生成”同一判定，台阶 / 半砖 / 栅栏 / 火把都不算），
     * 不是沙子那类会掉落的重力方块，也不是箱子那类方块实体。
     */
    public static boolean isNormalBlockItem(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        if (blockItem.getBlock() instanceof FallingBlock) {
            return false;
        }
        var state = blockItem.getBlock().defaultBlockState();
        if (state.hasBlockEntity()) {
            return false;
        }
        return state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /** 工具：带原版 {@code tool}（镐 / 斧 / 锹 / 锄）或 {@code weapon}（剑 / 矛 / 三叉戟）组件的物品。 */
    public static boolean isTool(ItemStack stack) {
        return stack.has(DataComponents.TOOL) || stack.has(DataComponents.WEAPON);
    }

    /** 受管僵尸的<b>手部</b>愿意拿的东西：正常方块或工具。护甲槽走 {@link #isArmorForSlot}，不放这里。 */
    public static boolean isAllowedItem(ItemStack stack) {
        return isNormalBlockItem(stack) || isTool(stack);
    }

    /**
     * 这个物品在这只生物身上是不是“护甲槽装备”：按原版 {@code getEquipmentSlotForItem} 选槽（尊重物品自带装备槽
     * 与 {@code canUseSlot}），并且该生物确实能把它装在这个槽上。判定与 {@code Mob#equipItemIfPossible} 的前两步一致，
     * 因此护甲槽能换装时 {@code canHoldItem} 才放行；装不进护甲槽的护甲仍不捡。
     */
    public static boolean isArmorForSlot(Mob mob, ItemStack stack) {
        EquipmentSlot slot = mob.getEquipmentSlotForItem(stack);
        return slot.isArmor() && mob.isEquippableInSlot(stack, slot);
    }

    /** 这只生物是否受本 mod 的拾取规则管。 */
    public static boolean governed(Mob mob) {
        return mob instanceof Zombie zombie && HordeZombies.isHordeZombie(zombie);
    }

    // ------------------------------------------------------------------
    // Mixin 入口
    // ------------------------------------------------------------------

    /**
     * {@code Mob#canHoldItem} 之前：受管僵尸的手部只对正常方块 / 工具放行；护甲槽装备放行给原版比较。
     * 返回 null = 不接管（非受管生物或本 mod 未启用，按原版）；非 null = 用它作为原版结果。
     */
    public static @Nullable Boolean restrictHolds(Mob mob, ItemStack stack) {
        return governed(mob) ? isAllowedItem(stack) || isArmorForSlot(mob, stack) : null;
    }

    /**
     * {@code Mob#pickUpItem} 之前：主手是正常方块、地上是工具、副手为空 → 先把主手方块整组挪到副手，
     * 让原版随后把工具装进空出来的主手。返回 true 表示已挪过（不取消原版，原版照常装工具）。
     */
    public static boolean beforeVanillaPickup(Mob mob, ItemStack ground) {
        if (!governed(mob) || !isTool(ground)) {
            return false;
        }
        ItemStack main = mob.getMainHandItem();
        if (!isNormalBlockItem(main) || !mob.getOffhandItem().isEmpty()) {
            return false;
        }
        mob.setItemSlot(EquipmentSlot.OFFHAND, main.copy());
        mob.setGuaranteedDrop(EquipmentSlot.OFFHAND);
        mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        return true;
    }

    /**
     * {@code Mob#pickUpItem} 之后：地上还剩正常方块，就并进副手。返回并进副手的数量，{@link #VANILLA} 表示没动。
     * 与原版一致地调用 {@code onItemPickup} / {@code take}，并像原版装备时那样把副手设为死亡必掉、标记不消失。
     */
    public static int fillOffhand(Mob mob, ServerLevel level, ItemEntity entity) {
        if (!governed(mob) || entity.isRemoved()) {
            return VANILLA;
        }
        ItemStack ground = entity.getItem();
        if (!isNormalBlockItem(ground)) {
            return VANILLA;
        }
        ItemStack offhand = mob.getOffhandItem();
        if (!offhand.isEmpty() && (!ItemStack.isSameItemSameComponents(offhand, ground) || offhand.getCount() >= offhand.getMaxStackSize())) {
            return VANILLA;
        }
        int moved;
        if (offhand.isEmpty()) {
            moved = Math.min(ground.getCount(), ground.getMaxStackSize());
            ItemStack taken = ground.copyWithCount(moved);
            mob.setItemSlot(EquipmentSlot.OFFHAND, taken);
            mob.setGuaranteedDrop(EquipmentSlot.OFFHAND);
        } else {
            moved = Math.min(ground.getCount(), offhand.getMaxStackSize() - offhand.getCount());
            offhand.grow(moved);
        }
        if (moved <= 0) {
            return VANILLA;
        }
        ground.shrink(moved);
        mob.onItemPickup(entity);
        mob.take(entity, moved);
        if (ground.isEmpty()) {
            entity.discard();
        }
        mob.setPersistenceRequired();
        return moved;
    }
}
