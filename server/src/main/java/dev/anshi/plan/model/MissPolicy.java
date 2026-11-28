package dev.anshi.plan.model;

/**
 * 漏服策略（PLAN-DSL §5）：三枚举预设，无自由文本、无模型生成（I-1）。
 * deadlineMin = plannedAt 之后多久仍未确认则由调度器记 MISSED（M2 升级链的时钟基准）：
 * - SKIP（"漏了就跳过"型，如降压药）：30 分钟，不安排再催/补服；
 * - TAKE_ASAP：240 分钟窗口内可补服提醒；
 * - HALVE_NOTICE：240 分钟（不自动决定补服，升级文案为"请咨询医生"）。
 */
public enum MissPolicy {
    SKIP,
    TAKE_ASAP,
    HALVE_NOTICE;

    public int deadlineMin() {
        return switch (this) {
            case SKIP -> 30;
            case TAKE_ASAP, HALVE_NOTICE -> 240;
        };
    }

    /** 长辈端服药卡上的策略文案。 */
    public String label() {
        return switch (this) {
            case SKIP -> "漏了就跳过，不补服";
            case TAKE_ASAP -> "240 分钟内可补服";
            case HALVE_NOTICE -> "是否补服请咨询医生，勿自行决定";
        };
    }
}
