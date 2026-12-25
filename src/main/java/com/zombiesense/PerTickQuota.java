package com.zombiesense;

/**
 * 每维度每 tick 的启动额度。只在服务端主线程使用。
 *
 * <p>额度按游戏时间归零；延迟的请求不消耗额度，也不记作失败，下一次导航重试时还能再申请。</p>
 */
final class PerTickQuota {

    private long tick = Long.MIN_VALUE;
    private int used;

    boolean tryAcquire(long now, int limit) {
        if (now != this.tick) {
            this.tick = now;
            this.used = 0;
        }
        if (limit <= 0 || this.used >= limit) {
            return false;
        }
        this.used++;
        return true;
    }
}
