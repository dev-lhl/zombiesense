package com.zombiesense.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.zombiesense.BreakerZombies;

import net.minecraft.world.entity.Mob;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * v0.4.3：breaker 开关下，僵尸“必定披甲”——直接让原版的“是否披甲”判定默认通过。
 *
 * <p>26.3 的 {@code Mob#populateDefaultEquipmentSlots} 先掷
 * {@code random.nextFloat() < 0.15F * difficulty.getSpecialMultiplier()}，通过后由原版自己完成整套披甲流程：
 * 材质（皮革 / 铜 / 金起手 + 3 次 10.87% 升级）、件数（头 → 胸 → 腿 → 脚，困难 10% / 其它 25% 提前停）、
 * 附魔（{@code populateDefaultEquipmentEnchantments}）。这里只把那一次 {@code nextFloat()} 的结果在 breaker
 * 下换成 {@code -1.0F}（必小于右侧，难度系数为 0 时也成立），之后的流程一行不动，不另写披甲逻辑。</p>
 *
 * <p>只看 {@code instanceof Zombie}（并排除僵尸猪灵）：{@code AbstractSkeleton} 也调用同一个 {@code super}
 * 方法，不受影响。原本不经过这个门槛的路径（{@code Drowned} / {@code ZombifiedPiglin} 重写本方法且不调
 * {@code super}、{@code CONVERSION} 跳过装备、本 mod 的 {@code spawnpack} 不调 {@code finalizeSpawn}）
 * 也完全不会被补甲。</p>
 */
@Mixin(Mob.class)
public abstract class MobArmorMixin {

    @ModifyExpressionValue(
            method = "populateDefaultEquipmentSlots(Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/DifficultyInstance;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextFloat()F", ordinal = 0))
    private float zombiesense$forceZombieArmorRoll(float original) {
        return BreakerZombies.shouldForceArmorRoll((Mob) (Object) this) ? -1.0F : original;
    }
}
