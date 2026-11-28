package dev.anshi.plan.model;

/** 方案状态（t_dose_plan.status）。变更=版本；EXPIRED 由 taper STOP_WITH_NOTICE 或停药触发。 */
public enum PlanStatus {
    ACTIVE, EXPIRED, CANCELLED
}
