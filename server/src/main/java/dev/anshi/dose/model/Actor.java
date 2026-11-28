package dev.anshi.dose.model;

/** 状态迁移触发者（t_dose_event.actor）：MISSED 只能 SCHEDULER、CANCELLED 只能 SYSTEM。 */
public enum Actor {
    ELDER, GUARDIAN, SCHEDULER, SYSTEM
}
