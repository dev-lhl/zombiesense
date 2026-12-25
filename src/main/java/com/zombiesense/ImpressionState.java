package com.zombiesense;

/**
 * 印象点的两种状态。
 */
public enum ImpressionState {
    /** 活跃：目标刚脱离索敌，位置每周期按目标实时位置刷新，刷新次数用尽后转不活跃。 */
    ACTIVE,
    /** 不活跃：位置冻结；仍然可以被“再次脱离索敌”重新激活，60 秒后销毁。 */
    INACTIVE
}
