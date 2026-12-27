package com.zombiesense;

/** 路径点寿命的纯计算，独立于 Minecraft 类型，便于策略自检。 */
final class PathPointLifetime {

    private PathPointLifetime() {
    }

    static long expiresAt(long createdTick, int lifetimeTicks) {
        return createdTick + Math.max(1L, lifetimeTicks);
    }

    static boolean isExpired(long now, long expiresAtTick) {
        return now >= expiresAtTick;
    }
}
