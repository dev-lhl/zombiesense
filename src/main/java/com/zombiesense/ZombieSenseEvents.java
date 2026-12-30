package com.zombiesense;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * 所有事件入口。全部服务端逻辑，客户端什么都不做。
 */
public final class ZombieSenseEvents {

    public static final ZombieSenseEvents INSTANCE = new ZombieSenseEvents();

    private ZombieSenseEvents() {
    }

    /**
     * 僵尸出现（刷出 / 区块加载 / 跨维度 / 转化）→ 补 {@link SeekImpressionGoal}、{@link BuildPathGoal}、{@link BreakBlocksGoal}
     * 与 {@link BreakLightSourceGoal}，
     * 旧策略下按 {@code sharedPathLength} 调大原版寻路长度；v0.4.5 默认的原版优先策略不再覆盖它。
     * v5：若存档级“彻底疯狂”开着，新刷新（非区块加载）的僵尸一律带上拆门属性；
     * “不生成小僵尸”开着时新刷新的小僵尸一律成年（小僵尸骑士也会从鸡上下来）。
     * v0.4.3 的“必定披甲”不在这里补：它在原版披甲判定处直接把门槛设为通过（见 {@code MobArmorMixin}），
     * 只有原本就会走到那一步骰甲的生成流程才会生效。
     */
    @SubscribeEvent
    public void onEntityJoinLevel(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Zombie zombie) || zombie.isRemoved()) {
            return;
        }
        Level level = event.getLevel();
        if (level.isClientSide() || !HordeZombies.isHordeZombie(zombie)) {
            return;
        }
        // 全局开关或本存档关闭时本 mod 完全不接管：不改新僵尸的难度／拾取属性，也不补自定义 Goal。
        if (!WorldConfig.active()) {
            return;
        }

        boolean newSpawn = !event.loadedFromDisk();
        if (newSpawn && WorldConfig.effectiveNoBabies() && zombie.isBaby()) {
            if (zombie.isPassenger()) {
                zombie.stopRiding();
            }
            zombie.setBaby(false);
        }
        // finalizeSpawn 在加入世界之前就已跑完（EntityType.create / NaturalSpawner），这里覆盖不会被它冲掉；
        // 区块加载进来的僵尸不算“新刷新”。
        if (BreakerZombies.forceAllSpawns() && newSpawn && !zombie.canBreakDoors()) {
            zombie.setCanBreakDoors(true);
        }
        // v0.4.1：会拆僵尸必然能捡东西。原版 Zombie#finalizeSpawn 只按 0.55 × 难度系数 的概率给
        // CanPickUpLoot（测试存档里刷怪蛋生成的僵尸就是 0），没开拾取的僵尸脚边有方块也永远不会捡。
        // 放在 forceAllSpawns 之后：/zombiesense insane true 后新刷新的僵尸先变成会拆僵尸，这里随即开拾取。
        if (BreakerZombies.hasPlayerSizedPickup(zombie)) {
            zombie.setCanPickUpLoot(true);
        }
        ensureGoals(zombie);
        // v0.4.5：原版优先策略不动 requiredPathLength，让普通追击按 follow_range 的原版预算走。
        // 旧策略仍保留原来的覆盖，供对照与回滚。
        if (!SenseConfig.VANILLA_FIRST_PATHFINDING.get()) {
            double sharedPathLength = SenseConfig.SHARED_PATH_LENGTH.get();
            if (sharedPathLength > 0.0D) {
                zombie.getNavigation().setRequiredPathLength((float) sharedPathLength);
            }
        }
    }

    /**
     * 僵尸的目标变化：
     * <ul>
     *     <li>索敌到目标 → 删除本群该目标的路径点，再把目标共享给附近的同群僵尸；</li>
     *     <li>直接换目标（A → B）→ B 的路径点删除，A 按脱离索敌处理；</li>
     *     <li>脱离索敌（目标被清空、目标还活着）→ 整群都已无人索敌该目标时创建 50 秒静态路径点。</li>
     * </ul>
     * <p>事件在赋值之前触发，所以此时 {@code getTargetUnchecked()} 仍是旧目标。
     * 共享目标时我们也会调用 {@code setTarget}，它同步再触发本事件；用 {@link SenseManager#propagating} 防止递归——
     * 传播中的事件只做“删除本群该目标的路径点”，不再共享、不建路径点。</p>
     */
    @SubscribeEvent
    public void onLivingChangeTarget(LivingChangeTargetEvent event) {
        if (!WorldConfig.active()) {
            return;
        }
        if (!(event.getEntity() instanceof Zombie zombie) || !HordeZombies.isHordeZombie(zombie)) {
            return;
        }
        if (!(zombie.level() instanceof ServerLevel level)) {
            return;
        }
        LivingEntity newTarget = event.getNewAboutToBeSetTarget();
        if (newTarget instanceof Player player
                && !TargetPolicyRules.canUsePlayerSqr(zombie.distanceToSqr(player))) {
            event.setCanceled(true);
            return;
        }
        SenseManager manager = SenseManager.peek(level);
        if (manager == null) {
            return;
        }
        if (newTarget != null) {
            if (SenseManager.propagating) {
                manager.forgetImpression(zombie, newTarget.getUUID(), "目标被群内共享索敌");
                return;
            }
            LivingEntity previous = zombie.getTargetUnchecked();
            if (previous != null && previous != newTarget) {
                manager.onTargetLost(zombie, previous);
            }
            manager.onTargetAcquired(zombie, newTarget);
            return;
        }
        LivingEntity oldTarget = zombie.getTargetUnchecked();
        if (oldTarget != null) {
            manager.onTargetLost(zombie, oldTarget);
        }
    }

    @SubscribeEvent
    public void onLevelTick(LevelTickEvent.Post event) {
        if (!WorldConfig.active()) {
            return;
        }
        if (event.getLevel() instanceof ServerLevel level) {
            SenseManager.get(level).tick();
            // v5：重型寻路的按区块分配在所有实体 tick 完之后统一发票据。
            HeavyPathScheduler.tick(level, level.getGameTime());
        }
    }

    @SubscribeEvent
    public void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            PathFallback.onLevelUnload(level);
            TeamBreaking.clearLevel(level);
            SenseManager.unload(level);
        }
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        PathFallback.clearRuntime();
        TeamBreaking.clearAll();
        SenseManager.clearAll();
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        SenseCommands.register(event.getDispatcher());
    }

    private static void ensureGoals(Zombie zombie) {
        // 26.2 没有 RegisterGoalsEvent，所以在实体加入世界时补 Goal；用类型判断保证幂等
        // （跨维度时同一个实体对象会再次触发 join）。
        boolean hasSeek = false;
        boolean hasBuild = false;
        boolean hasBreak = false;
        boolean hasLight = false;
        for (WrappedGoal wrapped : zombie.goalSelector.getAvailableGoals()) {
            hasSeek |= wrapped.getGoal() instanceof SeekImpressionGoal;
            hasBuild |= wrapped.getGoal() instanceof BuildPathGoal;
            hasBreak |= wrapped.getGoal() instanceof BreakBlocksGoal;
            hasLight |= wrapped.getGoal() instanceof BreakLightSourceGoal;
        }
        if (!hasSeek) {
            zombie.goalSelector.addGoal(SeekImpressionGoal.PRIORITY, new SeekImpressionGoal(zombie));
        }
        // 搭路排在拆方块之前：两者同优先级、同标志，条件互斥，先问搭路。
        if (!hasBuild) {
            zombie.goalSelector.addGoal(BuildPathGoal.PRIORITY, new BuildPathGoal(zombie));
        }
        if (!hasBreak) {
            zombie.goalSelector.addGoal(BreakBlocksGoal.PRIORITY, new BreakBlocksGoal(zombie));
        }
        if (!hasLight) {
            zombie.goalSelector.addGoal(BreakLightSourceGoal.PRIORITY, new BreakLightSourceGoal(zombie));
        }
    }
}
