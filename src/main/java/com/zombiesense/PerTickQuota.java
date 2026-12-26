package com.zombiesense;

/**
 * 每维度的重型寻路启动额度。只在服务端主线程使用。
 *
 * <p>除了每个获准 tick 的次数上限，还要求两次获准启动至少间隔若干 tick；默认 1 次、间隔 2 tick，
 * 即每维度最多每 2 tick 启动一次。延迟的请求不消耗额度，也不记作失败，下一次导航重试时还能再申请。</p>
 */
final class PerTickQuota {

    private long grantedTick = Long.MIN_VALUE;
    private int usedInGrantedTick;

    boolean tryAcquire(long now, int limit, int minIntervalTicks) {
        if (limit <= 0 || minIntervalTicks <= 0) {
            return false;
        }
        if (this.grantedTick == Long.MIN_VALUE || now - this.grantedTick >= minIntervalTicks) {
            this.grantedTick = now;
            this.usedInGrantedTick = 0;
        } else if (now != this.grantedTick) {
            return false;
        }
        if (this.usedInGrantedTick >= limit) {
            return false;
        }
        this.usedInGrantedTick++;
        return true;
    }
}
