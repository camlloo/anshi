package dev.anshi.dose.model;

/** 服药单状态。MISSED/ESCALATED 类迁移只能由调度器推进（M2 状态机收口）。 */
public enum DoseStatus {
    PENDING, TAKEN, SKIPPED, MISSED, CANCELLED
}
