package com.zombiesense;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * “会拆僵尸”：原版带 {@code canBreakDoors} 属性（困难下会拆木门）的僵尸。
 *
 * <p>本 mod 把这类僵尸的能力从“木门”推广到<b>硬度在 {@code [0, breakableMaxHardness]} 闭区间的实心方块</b>：</p>
 * <ul>
 *     <li><b>寻路</b>（v0.3.0 起只在<b>追逐目标或走向路径点</b>，且玩家不超过 35 格时启用）：这些方块在 A* 里视为可走并按硬度加破坏代价，
 *         细节见 {@link BreakPathfinding}；</li>
 *     <li><b>拆除</b>：走到跟前后由 {@link BreakBlocksGoal} 拆掉，耗时 = 硬度 × {@code breakTicksPerHardness}；</li>
 *     <li>木门仍交给原版拆门逻辑处理寻路，拆除则由 {@link BreakBlocksGoal} 兜底（非困难难度原版拆不了）。</li>
 * </ul>
 *
 * <p>“会拆”与否只看 {@link Zombie#canBreakDoors()}；配置 {@code forceAllBreakers}（局内用
 * {@code /zombiesense insane} 改写并保存，v0.4.2 起持久化）打开后，新刷新的僵尸全部带上这个属性。</p>
 *
 * <p>本类还登记“此刻是否正在走向路径点”（{@link #setSeeking}）：寻路 Mixin 只能看到 Mob，用这张弱引用表区分
 * “朝路径点走”和“原版随机游荡”——两者都没有目标，但只有前者允许拆墙。</p>
 */
public final class BreakerZombies {

    /** 正在走向路径点的僵尸（弱引用，僵尸卸载后自动清理）。只在服务端主线程读写。 */
    private static final Set<Zombie> SEEKING = Collections.newSetFromMap(new WeakHashMap<>());

    /** 破坏光源开关覆盖：null = 跟随配置，true/false = 命令强制。 */
    private static volatile Boolean lightOverride;

    /** 拆方块掉落开关覆盖：null = 跟随配置，true/false = 命令强制。会拆僵尸拆什么都走这一个开关。 */
    private static volatile Boolean dropsOverride;

    /** 搭路开关覆盖：null = 跟随配置，true/false = 命令强制。 */
    private static volatile Boolean buildOverride;

    private BreakerZombies() {
    }

    /** “所有新刷新的僵尸都会拆”的难度开关：读取配置 {@code forceAllBreakers}（v0.4.2 起持久化）。 */
    public static boolean forceAllSpawns() {
        return SenseConfig.FORCE_ALL_BREAKERS.get();
    }

    /**
     * 改写并保存难度开关 {@code forceAllBreakers}（v0.4.2：长期有效，重启后保持）。
     *
     * <p>先改内存值让本局立即生效，再写回 {@code config/zombiesense-local.toml}；写文件失败时记日志并返回 false
     * （本局仍生效，但重启后不会保留），由命令如实提示。</p>
     */
    public static boolean setForceAllSpawns(boolean enabled) {
        SenseConfig.FORCE_ALL_BREAKERS.set(enabled);
        try {
            SenseConfig.SPEC.save();
            return true;
        } catch (RuntimeException e) {
            ZombieSenseMod.LOGGER.warn("[僵尸感知] 写入 forceAllBreakers=" + enabled
                    + " 到配置文件失败；本局仍生效，重启后不会保留。", e);
            return false;
        }
    }

    /** 这只僵尸现在是否按本 mod 的“会拆僵尸”处理：总开关与拆方块功能开着 + 带拆门属性。 */
    public static boolean isBreaker(Zombie zombie) {
        return SenseConfig.ENABLED.get() && SenseConfig.BREAK_BLOCKS.get() && zombie.canBreakDoors();
    }

    /** Mob 版本，供寻路 Mixin 使用；僵尸猪灵和其它生物不算。 */
    public static boolean isBreaker(Mob mob) {
        return mob instanceof Zombie zombie && !(mob instanceof ZombifiedPiglin) && isBreaker(zombie);
    }

    /**
     * v0.4.3：breaker 开关下，是否让原版的“是否披甲”判定默认通过。
     *
     * <p>只作用于 {@code Mob#populateDefaultEquipmentSlots} 里的那一次概率门槛（0.15 × 特殊难度系数），
     * 由 {@code MobArmorMixin} 在结果上动手；材质、件数、附魔仍全走原版。只看 {@code Zombie}（僵尸猪灵本来
     * 就重写了该方法、不经过这个门槛，这里再排除一次与 {@link #isBreaker(Mob)} 的“不算僵尸猪灵”保持一致）；
     * 同用这个 {@code super} 方法的骷髅等其它生物不算。开关关闭时返回 false，披甲完全是原版概率。</p>
     */
    public static boolean shouldForceArmorRoll(Mob mob) {
        return SenseConfig.ENABLED.get() && forceAllSpawns()
                && mob instanceof Zombie zombie && HordeZombies.isHordeZombie(zombie);
    }

    /**
     * v0.4.1：会拆僵尸必然能捡东西，且拾取范围和玩家一样大。
     *
     * <p>原版 {@code Zombie#finalizeSpawn} 只按 {@code 0.55 × 难度系数} 的概率给 {@code CanPickUpLoot}
     * （测试存档里刷怪蛋生成的僵尸就是 0），没开拾取的僵尸脚边有方块也永远不会捡。另外原版 Mob 的拾取范围
     * 是碰撞箱外扩 (1, 0, 1)，比玩家（外扩 1.0 / 0.5 / 1.0）少半格高，也小于拆方块的 1.5 格。
     * 这里统一用“是不是会拆僵尸”判断：{@link ZombieSenseEvents#onEntityJoinLevel} 给它开拾取，
     * {@code MobMixin} 把它的拾取范围换成玩家的范围。{@code /zombiesense insane true} 之后新刷新的僵尸
     * 全部是会拆僵尸，所以全部必然捡、范围同玩家。</p>
     */
    public static boolean hasPlayerSizedPickup(Mob mob) {
        return mob instanceof Zombie zombie && HordeZombies.isHordeZombie(zombie) && isBreaker(zombie);
    }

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

    /**
     * 含破坏的寻路现在是否生效：会拆僵尸 + （正在追逐目标 或 正在走向路径点）+ 玩家距离不超过 35 格。
     * 原版游荡、穿村等无目的寻路一律按原版规则走，不会凭空拆墙；超过 35 格的玩家目标只允许原版寻路。
     */
    public static boolean isBreakPathfinding(Mob mob) {
        return SenseConfig.ENABLED.get()
                && isBreaker(mob)
                && (mob.getTarget() != null || isSeeking(mob))
                && ZombieTargetPolicy.allowsHeavyPathfinding(mob);
    }

    /**
     * v0.4.5：本次实际搜索是否允许把拆、搭邻居交给 {@link BreakPathfinding} / {@link BuildPathfinding}。
     *
     * <p>默认“原版优先”时，只有 {@link PathFallback} 正在为这只僵尸执行兜底才返回 true；普通追击与寻路
     * 完全使用原版邻居。旧的总是重型策略仍按 {@link #isBreakPathfinding} 全程启用，供对照和回滚。</p>
     */
    public static boolean isHeavyPathfinding(Mob mob) {
        if (SenseConfig.VANILLA_FIRST_PATHFINDING.get()) {
            // 热路径：普通寻路每个节点都会问一次；只有兜底临时标记命中的那只僵尸才返回 true。
            return PathFallback.isArmedFor(mob);
        }
        return isBreakPathfinding(mob);
    }

    /** {@link BreakBlocksGoal} 现在是否允许动手：与寻路条件一致。 */
    public static boolean canBreakNow(Zombie zombie) {
        return isBreakPathfinding(zombie);
    }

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
    // 光源
    // ------------------------------------------------------------------

    public static void setLightOverride(Boolean enabled) {
        lightOverride = enabled;
    }

    public static Boolean lightOverride() {
        return lightOverride;
    }

    /** 是否启用“主动破坏光源”：命令覆盖优先，否则跟随配置。 */
    public static boolean lightBreakingEnabled() {
        Boolean override = lightOverride;
        return override != null ? override : SenseConfig.BREAK_LIGHT_SOURCES.get();
    }

    // ------------------------------------------------------------------
    // 掉落
    // ------------------------------------------------------------------

    public static void setBuildOverride(Boolean enabled) {
        buildOverride = enabled;
    }

    /** 是否允许用主手方块搭路：命令覆盖优先，否则跟随配置。 */
    public static boolean buildPathEnabled() {
        Boolean override = buildOverride;
        return override != null ? override : SenseConfig.BUILD_PATH.get();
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
