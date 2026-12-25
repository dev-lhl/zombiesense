package com.zombiesense;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * 每个服务端维度一份：维护“强加载区块连成的群”和群内共享的索敌印象。
 *
 * <p>区块术语：原版 {@code ChunkLevel} 把完整加载的区块再分为</p>
 * <ul>
 *     <li><b>强加载</b>：{@code ENTITY_TICKING}（level ≤ 31，实体在里面会 tick）；</li>
 *     <li><b>弱加载</b>：{@code BLOCK_TICKING}（level ≤ 32，只有方块 tick，实体不 tick）。</li>
 * </ul>
 * <p>本 mod 的群只用<b>强加载区块</b>：玩家模拟距离内的区块 + {@code /forceload} 区块，
 * 逐块用 {@link ServerLevel#areEntitiesActuallyLoadedAndTicking(ChunkPos)} 校验；相邻只认共边
 * （上下左右），<b>斜角不算相邻</b>——区块是正方形，只碰到一个角不能叫连成一片。</p>
 *
 * <p>印象只在目标<b>脱离索敌</b>时诞生（{@link #onTargetLost}）；目标再次被直接索敌（含群内共享）时它的印象
 * <b>立刻销毁</b>（{@link #forgetImpression}）——路径点只在没人盯着目标时才有意义。每 tick 只做便宜的事：
 * 清理已死亡目标的印象、推进印象的“活跃跟踪 → 不活跃 → 销毁”生命周期、调试粒子（每 10 tick 一次）。
 * 到刷新周期才重建群、重建成员并做周期性目标共享。</p>
 */
public final class SenseManager {

    private static final Map<ServerLevel, SenseManager> MANAGERS = new WeakHashMap<>();

    /** 目标共享期间抑制 {@link net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent} 的重入。 */
    static boolean propagating;

    /** 调试粒子的大颗粒：dust 的存活时间与尺寸都随 scale 放大，scale 3.5 足够大、能挂好几秒。 */
    private static final DustParticleOptions ACTIVE_PARTICLE = new DustParticleOptions(0xFF2A00, 3.5F);
    private static final DustParticleOptions INACTIVE_PARTICLE = new DustParticleOptions(0x5B7CFF, 3.0F);

    /** 调试粒子开关覆盖：null = 跟随配置，true/false = 命令强制。 */
    private static volatile Boolean debugParticlesOverride;

    private final ServerLevel level;

    private final List<SenseGroup> groups = new ArrayList<>();

    /** 区块（打包 ChunkPos）-> 所属群，用于按位置找群。 */
    private final Map<Long, SenseGroup> chunkGroups = new HashMap<>();

    /** 僵尸 UUID -> 所属群，用于 Goal / 目标事件快速反查。 */
    private final Map<UUID, SenseGroup> memberGroups = new HashMap<>();

    private long lastRefreshTick = Long.MIN_VALUE;

    private int nextGroupId = 1;

    private SenseManager(ServerLevel level) {
        this.level = level;
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    public static SenseManager get(ServerLevel level) {
        return MANAGERS.computeIfAbsent(level, SenseManager::new);
    }

    public static SenseManager peek(ServerLevel level) {
        return MANAGERS.get(level);
    }

    public static void unload(ServerLevel level) {
        MANAGERS.remove(level);
    }

    /** 服务器停止：清空所有维度的管理器，避免静态表跨存档残留。 */
    public static void clearAll() {
        MANAGERS.clear();
    }

    public static void setDebugParticles(boolean enabled) {
        debugParticlesOverride = enabled;
    }

    public static void clearDebugParticlesOverride() {
        debugParticlesOverride = null;
    }

    public static boolean debugParticlesEnabled() {
        Boolean override = debugParticlesOverride;
        return override != null ? override : SenseConfig.DEBUG_PARTICLES.get();
    }

    // ------------------------------------------------------------------
    // 每 tick 驱动
    // ------------------------------------------------------------------

    public void tick() {
        if (!SenseConfig.ENABLED.get()) {
            return;
        }
        long now = this.level.getGameTime();
        this.pruneDeadTargets();
        this.tickImpressions(now);
        if (debugParticlesEnabled() && now % 10L == 0L) {
            this.emitDebugParticles();
        }
        if (this.lastRefreshTick != Long.MIN_VALUE
                && now - this.lastRefreshTick < SenseConfig.REFRESH_INTERVAL_TICKS.get()) {
            return;
        }
        this.lastRefreshTick = now;
        this.refresh(now);
    }

    private void refresh(long now) {
        this.rebuildGroups();
        this.rebuildMembers();
        for (int i = 0; i < this.groups.size(); i++) {
            this.shareObservedTargets(this.groups.get(i));
        }
    }

    /** 目标死亡 / 移除：印象立刻消失。实体只是卸载（{@code getEntity} 为 null）则按“取不到实时位置”处理。 */
    private void pruneDeadTargets() {
        if (this.groups.isEmpty()) {
            return;
        }
        for (int i = 0; i < this.groups.size(); i++) {
            Map<UUID, Impression> impressions = this.groups.get(i).impressions;
            if (impressions.isEmpty()) {
                continue;
            }
            Iterator<Map.Entry<UUID, Impression>> iterator = impressions.entrySet().iterator();
            while (iterator.hasNext()) {
                UUID targetId = iterator.next().getKey();
                Entity entity = this.level.getEntity(targetId);
                if (entity != null && (!entity.isAlive() || entity.isRemoved())) {
                    iterator.remove();
                }
            }
        }
    }

    /** 推进所有印象的生命周期：活跃跟踪按目标实时位置刷新，到期转不活跃，不活跃到期销毁。 */
    private void tickImpressions(long now) {
        if (this.groups.isEmpty()) {
            return;
        }
        int refreshTicks = SenseConfig.REFRESH_INTERVAL_TICKS.get();
        int maxTrailRefreshes = SenseConfig.LOST_REFRESHES.get();
        int inactiveLifetime = SenseConfig.INACTIVE_LIFETIME_TICKS.get();
        for (int i = 0; i < this.groups.size(); i++) {
            SenseGroup group = this.groups.get(i);
            if (group.impressions.isEmpty()) {
                continue;
            }
            Iterator<Impression> iterator = group.impressions.values().iterator();
            while (iterator.hasNext()) {
                Impression impression = iterator.next();
                boolean wasActive = impression.isActive();
                if (impression.tick(this.livePosOf(impression.targetId), now, refreshTicks, maxTrailRefreshes, inactiveLifetime)) {
                    if (SenseConfig.LOG_VERBOSE.get()) {
                        ZombieSenseMod.LOGGER.info("[僵尸感知] 群 #{} 的不活跃印象到期销毁：{}", group.id, impression.targetId);
                    }
                    iterator.remove();
                } else if (wasActive && !impression.isActive() && SenseConfig.LOG_VERBOSE.get()) {
                    ZombieSenseMod.LOGGER.info("[僵尸感知] 群 #{} 印象跟踪结束，转不活跃：{}", group.id, impression.targetId);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 群的重建：强加载区块 -> 4 邻接连通分量 -> 群
    // ------------------------------------------------------------------

    private void rebuildGroups() {
        LongSet tickingChunks = this.collectEntityTickingChunks();
        List<LongSet> components = buildComponents(tickingChunks);
        Map<Long, SenseGroup> oldChunkGroups = new HashMap<>(this.chunkGroups);
        List<SenseGroup> newGroups = new ArrayList<>(components.size());
        Map<Long, SenseGroup> newChunkGroups = new HashMap<>();
        Set<SenseGroup> assigned = new HashSet<>();

        for (int i = 0; i < components.size(); i++) {
            LongSet component = components.get(i);
            List<SenseGroup> hits = new ArrayList<>();
            LongIterator chunkIterator = component.iterator();
            while (chunkIterator.hasNext()) {
                SenseGroup candidate = oldChunkGroups.get(chunkIterator.nextLong());
                if (candidate != null && !hits.contains(candidate)) {
                    hits.add(candidate);
                }
            }
            SenseGroup survivor = null;
            for (int h = 0; h < hits.size(); h++) {
                SenseGroup candidate = hits.get(h);
                if (assigned.contains(candidate)) {
                    continue;
                }
                if (survivor == null || candidate.chunks.size() > survivor.chunks.size()) {
                    survivor = candidate;
                }
            }
            if (survivor == null) {
                survivor = new SenseGroup(this.nextGroupId++, component);
                if (SenseConfig.LOG_VERBOSE.get()) {
                    ZombieSenseMod.LOGGER.info("[僵尸感知] 群 #{} 成立：{} 个强加载区块", survivor.id, component.size());
                }
            } else {
                for (int h = 0; h < hits.size(); h++) {
                    SenseGroup candidate = hits.get(h);
                    if (candidate != survivor) {
                        survivor.absorb(candidate);
                    }
                }
                survivor.chunks = component;
            }
            assigned.add(survivor);
            newGroups.add(survivor);
            LongIterator fill = component.iterator();
            while (fill.hasNext()) {
                newChunkGroups.put(fill.nextLong(), survivor);
            }
        }

        this.groups.clear();
        this.groups.addAll(newGroups);
        this.chunkGroups.clear();
        this.chunkGroups.putAll(newChunkGroups);
        this.rehomeImpressions(newGroups, newChunkGroups);
    }

    /**
     * 群分裂后，印象点按自身位置归入覆盖那块区块的新群，而不是一律留在合并时挑出来的幸存群里。
     * 位置不在任何群里（所在区块不再强加载）的印象留在原群，等区块重新加载或到期销毁。
     */
    private void rehomeImpressions(List<SenseGroup> groups, Map<Long, SenseGroup> chunkGroups) {
        List<Impression> orphaned = new ArrayList<>();
        List<SenseGroup> homes = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            SenseGroup group = groups.get(i);
            if (group.impressions.isEmpty()) {
                continue;
            }
            orphaned.clear();
            homes.clear();
            Iterator<Impression> iterator = group.impressions.values().iterator();
            while (iterator.hasNext()) {
                Impression impression = iterator.next();
                SenseGroup home = chunkGroups.get(ChunkPos.pack(BlockPos.containing(impression.pos)));
                if (home != null && home != group) {
                    orphaned.add(impression);
                    homes.add(home);
                    iterator.remove();
                }
            }
            for (int j = 0; j < orphaned.size(); j++) {
                homes.get(j).absorbImpression(orphaned.get(j));
            }
        }
    }

    /**
     * 收集“强加载的完整加载区块”：玩家模拟距离内的区块 + /forceload 区块，逐个用
     * {@link ServerLevel#areEntitiesActuallyLoadedAndTicking(ChunkPos)} 校验
     * （要求区块已加载且状态为 ENTITY_TICKING，即强加载；只是 BLOCK_TICKING 的弱加载区块不算）。
     */
    private LongSet collectEntityTickingChunks() {
        LongSet result = new LongOpenHashSet();
        if (this.level.players().isEmpty() && this.level.getForceLoadedChunks().isEmpty()) {
            return result;
        }
        int simulationDistance = Math.max(1, this.level.getServer().getPlayerList().getSimulationDistance());
        List<ServerPlayer> players = this.level.players();
        for (int i = 0; i < players.size(); i++) {
            ChunkPos center = players.get(i).chunkPosition();
            for (int dx = -simulationDistance; dx <= simulationDistance; dx++) {
                for (int dz = -simulationDistance; dz <= simulationDistance; dz++) {
                    ChunkPos pos = new ChunkPos(center.x() + dx, center.z() + dz);
                    if (this.level.areEntitiesActuallyLoadedAndTicking(pos)) {
                        result.add(pos.pack());
                    }
                }
            }
        }
        LongIterator forced = this.level.getForceLoadedChunks().iterator();
        while (forced.hasNext()) {
            long chunk = forced.nextLong();
            if (this.level.areEntitiesActuallyLoadedAndTicking(ChunkPos.unpack(chunk))) {
                result.add(chunk);
            }
        }
        return result;
    }

    /** 把区块集合按 4 邻接（只认上下左右共边）切成连通分量；斜角相接不算相邻。 */
    private static List<LongSet> buildComponents(LongSet chunks) {
        List<LongSet> components = new ArrayList<>();
        if (chunks.isEmpty()) {
            return components;
        }
        LongOpenHashSet remaining = new LongOpenHashSet(chunks);
        ArrayDeque<Long> queue = new ArrayDeque<>();
        while (!remaining.isEmpty()) {
            long start = remaining.iterator().nextLong();
            remaining.remove(start);
            queue.addLast(start);
            LongOpenHashSet component = new LongOpenHashSet();
            while (!queue.isEmpty()) {
                long chunk = queue.removeFirst();
                component.add(chunk);
                int x = ChunkPos.getX(chunk);
                int z = ChunkPos.getZ(chunk);
                long[] neighbors = {
                        ChunkPos.pack(x + 1, z),
                        ChunkPos.pack(x - 1, z),
                        ChunkPos.pack(x, z + 1),
                        ChunkPos.pack(x, z - 1)
                };
                for (int i = 0; i < neighbors.length; i++) {
                    if (remaining.remove(neighbors[i])) {
                        queue.addLast(neighbors[i]);
                    }
                }
            }
            components.add(component);
        }
        return components;
    }

    private void rebuildMembers() {
        for (int i = 0; i < this.groups.size(); i++) {
            this.groups.get(i).members.clear();
        }
        this.memberGroups.clear();
        for (Entity entity : this.level.getAllEntities()) {
            if (!(entity instanceof Zombie zombie) || zombie.isRemoved()) {
                continue;
            }
            if (!HordeZombies.isHordeZombie(zombie)) {
                continue;
            }
            SenseGroup group = this.chunkGroups.get(zombie.chunkPosition().pack());
            if (group == null) {
                continue;
            }
            group.members.add(zombie);
            this.memberGroups.put(zombie.getUUID(), group);
        }
    }

    // ------------------------------------------------------------------
    // 目标共享
    // ------------------------------------------------------------------

    /** 收集群内“还被成员现场看到”的目标：成员拥有该目标、在跟随范围内、且有视线。 */
    private Map<UUID, LivingEntity> collectObserved(SenseGroup group) {
        Map<UUID, LivingEntity> observed = new HashMap<>();
        for (int i = 0; i < group.members.size(); i++) {
            Zombie zombie = group.members.get(i);
            LivingEntity target = zombie.getTarget();
            if (target == null || target == zombie || !target.isAlive() || target.isRemoved()) {
                continue;
            }
            double followRange = zombie.getAttributeValue(Attributes.FOLLOW_RANGE);
            if (zombie.distanceToSqr(target) > followRange * followRange) {
                continue;
            }
            if (!zombie.getSensing().hasLineOfSight(target)) {
                continue;
            }
            observed.putIfAbsent(target.getUUID(), target);
        }
        return observed;
    }

    /** 周期性目标共享：已经在追仍被群看见的目标的成员保持不动，其余成员被设成最近的可见目标。 */
    private void shareObservedTargets(SenseGroup group) {
        Map<UUID, LivingEntity> observed = this.collectObserved(group);
        if (observed.isEmpty()) {
            return;
        }
        this.shareTargets(group, observed);
    }

    /** 印象点满了：优先丢最旧的不活跃印象；全在活跃跟踪就返回 false（这次忽略新的脱离索敌事件）。 */
    private boolean makeRoom(SenseGroup group) {
        int max = SenseConfig.MAX_IMPRESSIONS_PER_GROUP.get();
        if (group.impressions.size() < max) {
            return true;
        }
        UUID oldest = null;
        long oldestTick = Long.MAX_VALUE;
        for (Map.Entry<UUID, Impression> entry : group.impressions.entrySet()) {
            Impression impression = entry.getValue();
            if (!impression.isActive() && (oldest == null || impression.inactiveSinceTick < oldestTick)) {
                oldestTick = impression.inactiveSinceTick;
                oldest = entry.getKey();
            }
        }
        if (oldest == null) {
            return false;
        }
        group.impressions.remove(oldest);
        return true;
    }

    /**
     * 把群内“还被看到”的目标共享给成员：已经在追某个仍被群看见的目标的成员保持不动（避免每秒抖动），
     * 其余成员被设成最近的可见目标。
     */
    private void shareTargets(SenseGroup group, Map<UUID, LivingEntity> observed) {
        double shareRange = SenseConfig.SHARE_RANGE.get();
        if (shareRange <= 0.0D || observed.isEmpty()) {
            return;
        }
        double shareRangeSqr = shareRange * shareRange;
        for (int i = 0; i < group.members.size(); i++) {
            Zombie zombie = group.members.get(i);
            LivingEntity current = zombie.getTargetUnchecked();
            if (current != null && current.isAlive() && !current.isRemoved()
                    && observed.containsKey(current.getUUID())
                    && zombie.distanceToSqr(current) <= shareRangeSqr) {
                continue;
            }
            LivingEntity best = null;
            double bestDistanceSqr = shareRangeSqr;
            for (LivingEntity candidate : observed.values()) {
                double distanceSqr = zombie.distanceToSqr(candidate);
                if (distanceSqr <= bestDistanceSqr) {
                    bestDistanceSqr = distanceSqr;
                    best = candidate;
                }
            }
            if (best == null || best == current) {
                continue;
            }
            setTargetShared(zombie, best);
        }
    }

    /**
     * 一只僵尸自己索敌到目标：销毁这个目标已有的印象（v0.3.0：目标再次被直接索敌，路径点即作废），
     * 再把目标共享给附近的同群僵尸。<b>不</b>产生印象——被直接索敌期间路径点没有意义。
     * 由 {@link net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent} 调用。
     */
    public void onTargetAcquired(Zombie source, LivingEntity target) {
        if (target == null || target == source || !target.isAlive() || target.isRemoved()) {
            return;
        }
        this.forgetImpression(target.getUUID(), "目标再次被直接索敌");
        SenseGroup group = this.memberGroups.get(source.getUUID());
        if (group == null) {
            // 群还没建立（刚加载/还没到第一次刷新）：交给下一个刷新周期处理。
            return;
        }

        double shareRange = SenseConfig.SHARE_RANGE.get();
        if (shareRange <= 0.0D) {
            return;
        }
        double shareRangeSqr = shareRange * shareRange;
        for (int i = 0; i < group.members.size(); i++) {
            Zombie member = group.members.get(i);
            if (member == source) {
                continue;
            }
            LivingEntity current = member.getTargetUnchecked();
            if (current == target) {
                continue;
            }
            if (member.distanceToSqr(target) > shareRangeSqr) {
                continue;
            }
            // 正在贴身打别的目标（4 格内）就不抢，避免把已经贴脸的近战拉走。
            if (current != null && current.isAlive() && member.distanceToSqr(current) <= 16.0D) {
                continue;
            }
            setTargetShared(member, target);
        }
    }

    /**
     * 销毁本维度所有群里某个目标的印象，返回是否真的销毁了。
     * 直接索敌与群内共享索敌都调用；共享时事件在遍历成员途中触发，这里只动印象表，不碰成员表。
     */
    public boolean forgetImpression(UUID targetId, String reason) {
        boolean removed = false;
        for (int i = 0; i < this.groups.size(); i++) {
            SenseGroup group = this.groups.get(i);
            if (group.impressions.remove(targetId) != null) {
                removed = true;
                if (SenseConfig.LOG_VERBOSE.get()) {
                    ZombieSenseMod.LOGGER.info("[僵尸感知] 群 #{} 印象销毁（{}）：{}", group.id, reason, targetId);
                }
            }
        }
        return removed;
    }

    /**
     * 一只僵尸脱离索敌（目标被清空，但目标还活着）：在群里建 / 重置该目标的印象，
     * 从这一刻开始一段“活跃跟踪”——每个刷新周期按目标实时位置刷新一次，用尽后转不活跃、60 秒后销毁。
     * 从目标 A 直接切换到目标 B 时，A 也按脱离索敌处理。
     * 由 {@link net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent} 调用。
     */
    public void onTargetLost(Zombie source, LivingEntity target) {
        if (target == source || !target.isAlive() || target.isRemoved()) {
            return;
        }
        SenseGroup group = this.memberGroups.get(source.getUUID());
        if (group == null) {
            return;
        }
        long now = this.level.getGameTime();
        Impression impression = group.impressions.get(target.getUUID());
        if (impression == null) {
            if (!this.makeRoom(group)) {
                return;
            }
            impression = new Impression(target.getUUID(), target.position(), now);
            group.impressions.put(target.getUUID(), impression);
            if (SenseConfig.LOG_VERBOSE.get()) {
                ZombieSenseMod.LOGGER.info("[僵尸感知] 群 #{} 目标脱离索敌，新建印象：{} @ {}",
                        group.id, target.getName().getString(), target.position());
            }
        } else {
            if (SenseConfig.LOG_VERBOSE.get()) {
                ZombieSenseMod.LOGGER.info("[僵尸感知] 群 #{} 目标再次脱离索敌，重新跟踪：{}", group.id, target.getUUID());
            }
            impression.beginTrail(target.position(), now);
        }
    }

    /** 目标实体当前坐标；实体已卸载 / 死亡 / 移除时返回 null。 */
    @Nullable
    private Vec3 livePosOf(UUID targetId) {
        Entity live = this.level.getEntity(targetId);
        if (live instanceof LivingEntity living && living.isAlive() && !living.isRemoved()) {
            return living.position();
        }
        return null;
    }

    private static void setTargetShared(Zombie zombie, LivingEntity target) {
        if (zombie.getTargetUnchecked() == target) {
            return;
        }
        propagating = true;
        try {
            zombie.setTarget(target);
        } finally {
            propagating = false;
        }
    }

    // ------------------------------------------------------------------
    // 查询 / 调试
    // ------------------------------------------------------------------

    /** 某只僵尸当前属于哪个群；不在任何群里返回 null。 */
    public SenseGroup groupOf(Entity entity) {
        return this.memberGroups.get(entity.getUUID());
    }

    public List<SenseGroup> snapshot() {
        return new ArrayList<>(this.groups);
    }

    /** 调试命令：清空本维度所有印象点，返回清掉的枚数。 */
    public int clearImpressions() {
        int count = 0;
        for (int i = 0; i < this.groups.size(); i++) {
            SenseGroup group = this.groups.get(i);
            count += group.impressions.size();
            group.impressions.clear();
        }
        return count;
    }

    public ServerLevel level() {
        return this.level;
    }

    /**
     * 开发者调试粒子：大颗、存活数秒、原地不动，每 10 tick 补一次。
     * 活跃 = 橙红大颗粒；不活跃 = 蓝色大颗粒。默认关闭，用 {@code /zombiesense particles} 开。
     */
    private void emitDebugParticles() {
        for (int i = 0; i < this.groups.size(); i++) {
            SenseGroup group = this.groups.get(i);
            for (Impression impression : group.impressions.values()) {
                if (impression.isActive()) {
                    this.level.sendParticles(ACTIVE_PARTICLE,
                            impression.pos.x, impression.pos.y + 1.0D, impression.pos.z,
                            3, 0.35D, 0.5D, 0.35D, 0.0D);
                } else {
                    this.level.sendParticles(INACTIVE_PARTICLE,
                            impression.pos.x, impression.pos.y + 1.0D, impression.pos.z,
                            2, 0.35D, 0.5D, 0.35D, 0.0D);
                }
            }
        }
    }
}
