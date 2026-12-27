package com.zombiesense;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;

/**
 * v0.4.9 的目标保留与玩家距离规则。数值用平方比较，避免开方。
 *
 * <p>普通原版目标保留在 {@code TargetGoal} 里设为 200 tick；这里同时充当 mod 自身的安全计时器，
 * 因为 mod 直接共享出去的目标不一定有正在运行的 {@code TargetGoal} 帮它倒计时。</p>
 *
 * <p>玩家距离分三档：不超过 35 格可启用重型拆／搭寻路；超过 35 格只用原版寻路；超过 70 格不再
 * 接受、保持或走向这个玩家。没有实时玩家实体时，旧的静态路径点仍可按原版寻路寻找，但不会启用重型寻路。</p>
 */
public final class ZombieTargetPolicy {

    private ZombieTargetPolicy() {
    }

    /** 非玩家目标不受距离分档影响。 */
    static boolean canTargetPlayer(Mob mob, LivingEntity target) {
        return !(target instanceof Player player) || TargetPolicyRules.canUsePlayerSqr(mob.distanceToSqr(player));
    }

    /** 看向玩家的静态路径点是否仍值得走；玩家实体暂时取不到时保留这段记忆。 */
    static boolean canSeekImpression(Impression impression, Zombie zombie, ServerLevel level) {
        if (!impression.playerTarget) {
            return true;
        }
        Entity live = level.getEntity(impression.targetId);
        if (!(live instanceof Player player)) {
            return true;
        }
        return TargetPolicyRules.canUsePlayerSqr(zombie.distanceToSqr(player));
    }

    /**
     * 当前这次寻路是否还允许带拆、搭规则。追玩家或走向玩家路径点时看当前实时距离；
     * 玩家取不到就没有“35 格内”的证据，只允许原版寻路。其他目标维持原逻辑。
     */
    static boolean allowsHeavyPathfinding(Mob mob) {
        LivingEntity target = mob.getTarget();
        if (target instanceof Player player) {
            return TargetPolicyRules.withinHeavyPathRangeSqr(mob.distanceToSqr(player));
        }
        if (!BreakerZombies.isSeeking(mob)) {
            return true;
        }
        Impression impression = SeekImpressionGoal.currentImpression(mob);
        if (impression == null) {
            return false;
        }
        if (!impression.playerTarget) {
            return true;
        }
        Entity live = mob.level().getEntity(impression.targetId);
        return live instanceof Player player
                && TargetPolicyRules.withinHeavyPathRangeSqr(mob.distanceToSqr(player));
    }
}
