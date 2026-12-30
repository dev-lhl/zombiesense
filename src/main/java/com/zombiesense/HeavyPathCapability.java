package com.zombiesense;

/**
 * v5：一只僵尸此刻能启用哪种重型寻路。
 *
 * <ul>
 *     <li>{@link #BREAK}：会拆僵尸（带原版 canBreakDoors）且存档开着“寻路含破坏”；</li>
 *     <li>{@link #BUILD}：手里有正常方块且存档开着“寻路含搭建”——不会拆的僵尸也能靠手里的方块获得搭建预算；</li>
 *     <li>{@link #BOTH}：又能拆又能搭。</li>
 * </ul>
 *
 * <p>顺位（{@link #tier()}）：又能拆又能搭 &gt; 只能拆 &gt; 只能搭，供 {@link HeavyPathScheduler} 在同一区块冷却期内排队分配。</p>
 */
public enum HeavyPathCapability {
    NONE(0),
    BUILD(1),
    BREAK(2),
    BOTH(3);

    private final int tier;

    HeavyPathCapability(int tier) {
        this.tier = tier;
    }

    public boolean canBreak() {
        return this == BREAK || this == BOTH;
    }

    public boolean canBuild() {
        return this == BUILD || this == BOTH;
    }

    /** 分配顺位：越大越优先。 */
    public int tier() {
        return this.tier;
    }

    public static HeavyPathCapability of(boolean canBreak, boolean canBuild) {
        if (canBreak && canBuild) {
            return BOTH;
        }
        if (canBreak) {
            return BREAK;
        }
        if (canBuild) {
            return BUILD;
        }
        return NONE;
    }
}
