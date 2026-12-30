package com.zombiesense;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/**
 * v5 团队化拆方块：一只会拆僵尸认定了要拆的方块后，<b>同一区块</b>内、站在方块够得着范围内的其他会拆僵尸
 * 也会“顺手”对它施加裂痕——帮手越多拆得越快。
 *
 * <p>实现：{@link BreakBlocksGoal} 在 start / stop 时登记 / 注销当前认定的方块（{@link #register} /
 * {@link #unregister}），每 tick 用 {@link #helpers} 找帮手。帮手只加进度、挥臂、出敲击声，<b>不</b>负责最终拆除
 * （仍由认定者按原版节奏走 {@code CommonHooks.canEntityDestroy} 与 {@code destroyBlock}），所以保护类 mod 与
 * mobGriefing 的约束不会被绕过。只有会拆僵尸参与；不会拆的普通僵尸围观不动手。</p>
 *
 * <p>按用户定义的“同区块”判定：帮手与方块必须在同一个区块，再叠加与认定者相同的 1.5 格水平够得着范围。</p>
 */
public final class TeamBreaking {

    /** 与 {@link BreakBlocksGoal} 相同的够得着量法：忽略 Y，脚底到方块格原点的水平距离 ≤ 1.5 格。 */
    private static final double REACH_SQR = 2.25D;

    /** 本维度正在被拆的方块 -> 认定者。同一方块被两只僵尸各自认定时，后来者覆盖（帮手仍按位置统计）。 */
    private static final Map<ServerLevel, Map<BlockPos, Zombie>> ACTIVE = new WeakHashMap<>();

    private TeamBreaking() {
    }

    public static void register(Zombie owner, BlockPos pos) {
        if (owner.level() instanceof ServerLevel level) {
            ACTIVE.computeIfAbsent(level, ignored -> new HashMap<>()).put(pos.immutable(), owner);
        }
    }

    public static void unregister(Zombie owner, BlockPos pos) {
        if (owner.level() instanceof ServerLevel level) {
            Map<BlockPos, Zombie> active = ACTIVE.get(level);
            if (active != null && active.remove(pos, owner) && active.isEmpty()) {
                ACTIVE.remove(level);
            }
        }
    }

    /**
     * 此刻愿意搭把手的会拆僵尸：与方块同区块、活着、不是认定者、自己也有拆的资格、够得着。
     * 结果每 tick 重新计算，不做缓存。
     */
    public static List<Zombie> helpers(ServerLevel level, Zombie owner, BlockPos pos) {
        long chunk = ChunkPos.pack(pos);
        List<Zombie> nearby = level.getEntitiesOfClass(Zombie.class, new AABB(pos).inflate(1.5D, 1.0D, 1.5D),
                zombie -> zombie != owner && zombie.isAlive() && !zombie.isNoAi());
        List<Zombie> helpers = new ArrayList<>(nearby.size());
        for (Zombie zombie : nearby) {
            if (zombie.chunkPosition().pack() != chunk || !BreakerZombies.canBreakNow(zombie)) {
                continue;
            }
            double dx = pos.getX() - zombie.getX();
            double dz = pos.getZ() - zombie.getZ();
            if (dx * dx + dz * dz > REACH_SQR) {
                continue;
            }
            helpers.add(zombie);
        }
        return helpers;
    }

    /** 调试：本维度此刻有多少方块正在被团队拆。 */
    public static int activeCount(ServerLevel level) {
        Map<BlockPos, Zombie> active = ACTIVE.get(level);
        return active == null ? 0 : active.size();
    }

    /** 世界卸载时清掉本维度的登记（防止残留的僵尸引用拖住旧世界）。 */
    public static void clearLevel(ServerLevel level) {
        ACTIVE.remove(level);
    }

    /** 服务器停止时清空全部登记。 */
    public static void clearAll() {
        ACTIVE.clear();
    }
}
