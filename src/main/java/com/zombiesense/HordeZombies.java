package com.zombiesense;

import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;

/**
 * 哪些僵尸参与“同群共享敌人”。
 */
public final class HordeZombies {

    private HordeZombies() {
    }

    /**
     * 原版全部 {@link Zombie} 子类都算：僵尸、僵尸村民、尸壳、溺尸，以及其它 mod 注册的僵尸类。
     *
     * <p>僵尸猪灵（{@link ZombifiedPiglin}）是中立生物，只在被激怒时攻击，不纳入“僵尸群”，
     * 否则会出现整群僵尸猪灵被一只玩家索敌就一起冲锋的怪行为。</p>
     */
    public static boolean isHordeZombie(Zombie zombie) {
        return !(zombie instanceof ZombifiedPiglin);
    }
}
