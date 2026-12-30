package com.zombiesense.mixin;

import com.zombiesense.HordeZombies;
import com.zombiesense.TargetPolicyRules;
import com.zombiesense.WorldConfig;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.monster.zombie.Zombie;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 把本 mod 所管僵尸的普通目标保留从原版 60 延长到存档级配置的“看不见仍索敌时长”（默认 200）。
 *
 * <p>只改构造时的默认值：原版 HurtByTargetGoal 会在 start 时显式设为 300，仍由原版保留；
 * 其他目标若自己调用 setUnseenMemoryTicks 也会覆盖这里。局内改值后由 {@link SenseManager} 刷新已有 Goal。
 * 总开关关闭时完全不改原版。</p>
 */
@Mixin(TargetGoal.class)
public abstract class TargetGoalMixin {

    @Shadow
    protected int unseenMemoryTicks;

    @Inject(method = "<init>(Lnet/minecraft/world/entity/Mob;ZZ)V", at = @At("RETURN"))
    private void zombiesense$extendOrdinaryTargetMemory(
            Mob mob, boolean mustSee, boolean mustReach, CallbackInfo ci) {
        if (mob instanceof Zombie zombie
                && HordeZombies.isHordeZombie(zombie)) {
            this.unseenMemoryTicks = WorldConfig.effectiveUnseenMemoryTicks();
        }
    }
}
