package dev.anshi.plan.model;

/**
 * 漏服策略（PLAN-DSL §5）：三枚举预设，无自由文本、无模型生成（I-1）。
 * SKIP：漏了就跳过并记漏服；TAKE_ASAP：窗口内补服提醒（默认 240 分钟），超时记漏；
 * HALVE_NOTICE：不自动决定，推送监督者"请咨询医生"占位文案。
 */
public enum MissPolicy {
    SKIP,
    TAKE_ASAP,
    HALVE_NOTICE;

    /** 补服窗口（分钟），M2 的升级链使用；非 TAKE_ASAP 返回 0。 */
    public int deadlineMin() {
        return this == TAKE_ASAP ? 240 : 0;
    }
}
