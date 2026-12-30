package com.zombiesense;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;

/**
 * v5 的行为门控集中地：一只僵尸此刻能拆吗、能搭吗、是否在追 / 找，以及重型寻路该给它哪种预算。
 *
 * <p>“会拆僵尸”= 原版带 {@code canBreakDoors} 属性（困难下会拆木门）的僵尸。本 mod 把它的能力推广到
 * <b>硬度在 {@code [0, breakableMaxHardness]} 闭区间的实心方块</b>：寻路时视为可走并按硬度加代价
 * （{@link BreakPathfinding}），走到跟前由 {@link BreakBlocksGoal} 拆掉，耗时 = 硬度 × {@code breakTicksPerHardness}。</p>
 *
 * <p>v5 起是否允许拆 / 搭是存档级配置（{@link WorldConfig#BREAK_PATH} / {@link WorldConfig#BUILD_PATH}）；
 * <b>手里有正常方块的僵尸即使不会拆也能启用重型寻路，但只有搭建预算</b>（{@link HeavyPathCapability#BUILD}）。
 * 所有判断都以 {@link WorldConfig#active()}（全局开关 + 本存档启用）和“对哪些僵尸生效”为前提。</p>
 *
 * <p>本类还登记“此刻是否正在走向路径点”（{@link #setSeeking}）：寻路 Mixin 只能看到 Mob，用这张弱引用表区分
 * “朝路径点走”和“原版随机游荡”——两者都没有目标，但只有前者允许拆墙 / 搭路。</p>
 */
public final class BreakerZombies {

    /** 正在走向路径点的僵尸（弱引用，僵尸卸载后自动清理）。只在服务端主线程读写。 */
    private static final Set<Mob> SEEKING = Collections.newSetFromMap(new WeakHashMap<>());

    /** 破坏光源开关覆盖：null = 跟随配置，true/false = 命令强制。 */
    private static volatile Boolean lightOverride;

    /** 拆方块掉落开关覆盖：null = 跟随配置，true/false = 命令强制。会拆僵尸拆什么都走这一个开关。 */
    private static volatile Boolean dropsOverride;

    private BreakerZombies() {
    }

    // ------------------------------------------------------------------
    // 启用前提
    // ------------------------------------------------------------------

    /** “彻底疯狂”：所有新刷新的僵尸都会拆。读取存档级配置 {@code insane}。 */
    public static boolean forceAllSpawns() {
        return WorldConfig.active() && WorldConfig.effectiveInsane();
    }

    /**
     * 改写并保存“彻底疯狂”（存档级自定义值）。预设生效时只改自定义存的值，要等切回【自定义】才生效。
     * 先改内存值，再写回存档配置；
     * 写文件失败时记日志并返回 false（本局仍生效），由命令如实提示。
     */
    public static boolean setForceAllSpawns(boolean enabled) {
        WorldConfig.INSANE.set(enabled);
        return WorldConfig.save();
    }

    /** 这只僵尸现在是否按本 mod 的“会拆僵尸”处理：启用中 + 寻路含破坏 + 带拆门属性 + 在生效列表里。 */
    public static boolean isBreaker(Zombie zombie) {
        return WorldConfig.effectiveBreakPath() && zombie.canBreakDoors() && HordeZombies.isHordeZombie(zombie);
    }

    /** Mob 版本，供寻路 Mixin 使用：非僵尸一律不算。 */
    public static boolean isBreaker(Mob mob) {
        return mob instanceof Zombie zombie && isBreaker(zombie);
    }

    /** 这只僵尸现在能不能用手里的方块搭路：启用中 + 寻路含搭建 + 受管 + 手里有正常方块 + mobGriefing 允许。 */
    public static boolean canBuild(Mob mob) {
        if (!(mob instanceof Zombie zombie) || !HordeZombies.isHordeZombie(zombie)
                || !WorldConfig.effectiveBuildPath() || BuildPathfinding.heldBuildBlock(mob) == null) {
            return false;
        }
        // 与真正放置前同一道门：mobGriefing 不允许就当作手里没有可用方块。
        return mob.level() instanceof ServerLevel serverLevel
                && EventHooks.canEntityGrief(serverLevel, mob);
    }

    /** 这只僵尸此刻的重型寻路能力：拆预算看“会拆”，搭建预算看手里有没有方块。 */
    public static HeavyPathCapability heavyCapability(Mob mob) {
        if (!(mob instanceof Zombie zombie) || !HordeZombies.isHordeZombie(zombie)) {
            return HeavyPathCapability.NONE;
        }
        return HeavyPathCapability.of(isBreaker(zombie), canBuild(mob));
    }

    /** 是否正在追逐目标或走向路径点（原版游荡、穿村等无目的寻路一律不启用重型规则）。 */
    public static boolean isEngaged(Mob mob) {
        return mob.getTarget() != null || isSeeking(mob);
    }

    /** 玩家距离分档是否允许重型寻路（追玩家 / 走向玩家路径点时看实时距离，见 {@link ZombieTargetPolicy}）。 */
    public static boolean inHeavyRange(Mob mob) {
        return ZombieTargetPolicy.allowsHeavyPathfinding(mob);
    }

    /**
     * v0.4.5 起默认“原版优先”：只有 {@link PathFallback} 正在为这只僵尸执行兜底、或它持有调度器票据时，
     * 本次实际搜索才允许把拆、搭邻居交给 {@link BreakPathfinding} / {@link BuildPathfinding}；
     * 普通追击与寻路完全使用原版邻居。旧的总是重型策略仍按配置切回，供对照与回滚。
     *
     * @return 本次搜索生效的能力；{@link HeavyPathCapability#NONE} 表示按原版走
     */
    public static HeavyPathCapability capabilityOf(Mob mob) {
        HeavyPathCapability armed = PathFallback.armedCapability(mob);
        if (armed != null) {
            return armed;
        }
        if (SenseConfig.VANILLA_FIRST_PATHFINDING.get()) {
            return HeavyPathCapability.NONE;
        }
        return heavyCandidate(mob);
    }

    /** 有资格申请重型寻路（能力非空 + 在追 / 找 + 距离允许），不管此刻是否真的启用。 */
    public static HeavyPathCapability heavyCandidate(Mob mob) {
        HeavyPathCapability capability = heavyCapability(mob);
        if (capability == HeavyPathCapability.NONE || !isEngaged(mob) || !inHeavyRange(mob)) {
            return HeavyPathCapability.NONE;
        }
        return capability;
    }

    /** 兼容旧调用：本次搜索是否允许重型规则。 */
    public static boolean isHeavyPathfinding(Mob mob) {
        return capabilityOf(mob) != HeavyPathCapability.NONE;
    }

    /** 是否在追逐目标或走向路径点，且玩家距离允许重型寻路（与申请条件一致）。 */
    public static boolean isBreakPathfinding(Mob mob) {
        return heavyCandidate(mob) != HeavyPathCapability.NONE;
    }

    /** {@link BreakBlocksGoal} 现在是否允许动手：会拆 + 在追 / 找 + 距离允许。 */
    public static boolean canBreakNow(Zombie zombie) {
        return isBreaker(zombie) && isEngaged(zombie) && inHeavyRange(zombie);
    }

    /** {@link BuildPathGoal} 现在是否允许搭：能搭 + 在追 / 找 + 距离允许。 */
    public static boolean canBuildNow(Mob mob) {
        return canBuild(mob) && isEngaged(mob) && inHeavyRange(mob);
    }

    /**
     * 僵尸“必定披甲”：存档级配置开着时，让原版“是否披甲”的概率判定默认通过。
     * 只作用于 {@code Mob#populateDefaultEquipmentSlots} 的那一次门槛，由 {@code MobArmorMixin} 在结果上动手。
     */
    public static boolean shouldForceArmorRoll(Mob mob) {
        return WorldConfig.active() && WorldConfig.effectiveAlwaysArmored()
                && mob instanceof Zombie zombie && HordeZombies.isHordeZombie(zombie);
    }

    /**
     * 会拆僵尸必然能捡东西，且拾取范围和玩家一样大（原版只按 0.55 × 难度系数随机给 CanPickUpLoot）。
     * 由 {@link ZombieSenseEvents#onEntityJoinLevel} 开拾取，{@code MobMixin} 换拾取范围。
     */
    public static boolean hasPlayerSizedPickup(Mob mob) {
        return mob instanceof Zombie zombie && isBreaker(zombie);
    }

    // ------------------------------------------------------------------
    // 正在走向路径点
    // ------------------------------------------------------------------

    /** 标记 / 取消“正在走向路径点”。由 {@link SeekImpressionGoal} 在 start / stop 时调用。 */
    public static void setSeeking(Zombie zombie, boolean seeking) {
        if (seeking) {
            SEEKING.add(zombie);
        } else {
            SEEKING.remove(zombie);
        }
    }

    public static boolean isSeeking(Mob mob) {
        return SEEKING.contains(mob);
    }

    // ------------------------------------------------------------------
    // 方块判定
    // ------------------------------------------------------------------

    /** 这个位置的方块是否“会拆僵尸”可以拆：有碰撞、不是流体、硬度在闭区间内。容器也一样拆，内容物按原版掉落。 */
    public static boolean isBreakable(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.getCollisionShape(level, pos).isEmpty()) {
            return false;
        }
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0.0F || hardness > SenseConfig.BREAKABLE_MAX_HARDNESS.get()) {
            return false;
        }
        return true;
    }

    /** 拆掉这个方块需要的 tick 数：硬度 × 每点硬度耗时；硬度 0 也至少 1 tick。 */
    public static int breakTicks(BlockGetter level, BlockPos pos) {
        float hardness = level.getBlockState(pos).getDestroySpeed(level, pos);
        return Math.max(1, (int) Math.ceil(hardness * (double) SenseConfig.BREAK_TICKS_PER_HARDNESS.get()));
    }

    /**
     * 完整实心方块、脚下也是实心地面、头顶没有碰撞：僵尸能直接跳上去，不必拆。
     * 寻路改判时保留这类方块的原版判定，让 A* 走“跳上去”而不是“拆掉”。
     */
    static boolean isSteppableCube(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.isCollisionShapeFullBlock(level, pos)) {
            return false;
        }
        BlockPos below = pos.below();
        BlockPos above = pos.above();
        return level.getBlockState(below).isCollisionShapeFullBlock(level, below)
                && level.getBlockState(above).getCollisionShape(level, above).isEmpty();
    }

    // ------------------------------------------------------------------
    // 开关（配置 + 命令覆盖）
    // ------------------------------------------------------------------

    public static void setLightOverride(Boolean enabled) {
        lightOverride = enabled;
    }

    public static Boolean lightOverride() {
        return lightOverride;
    }

    /**
     * 是否启用“主动破坏光源”：命令覆盖优先，否则跟随配置；并且受“寻路含破坏”总约束——
     * 存档关掉破坏后僵尸什么都不拆，包括火把。
     */
    public static boolean lightBreakingEnabled() {
        if (!WorldConfig.effectiveBreakPath()) {
            return false;
        }
        Boolean override = lightOverride;
        return override != null ? override : SenseConfig.BREAK_LIGHT_SOURCES.get();
    }

    /** 是否允许用手里方块搭路：存档级配置“寻路含搭建”。 */
    public static boolean buildPathEnabled() {
        return WorldConfig.active() && WorldConfig.effectiveBuildPath();
    }

    public static void setDropsOverride(Boolean enabled) {
        dropsOverride = enabled;
    }

    public static Boolean dropsOverride() {
        return dropsOverride;
    }

    /** 会拆僵尸拆掉的方块是否掉落物品（拆墙与拆光源共用）：命令覆盖优先，否则跟随配置。 */
    public static boolean dropsEnabled() {
        Boolean override = dropsOverride;
        return override != null ? override : SenseConfig.BREAK_DROPS.get();
    }
}
