package dev.anshi.dose.model;

/** ZSET 延迟任务种类：一剂药按 missPolicy 生成 2-4 个延迟点到。 */
public enum TaskKind {
    REMIND,     // plannedAt 提醒
    RE_REMIND,  // T+30min 再催（仅 deadline>30 的策略注册），置 escalation_stage=1
    ESCALATE,   // T+2h 升级家人（仅 deadline>120 的策略注册），置 escalation_stage=2
    MISS        // plannedAt+deadline 记漏服（全部策略）
}
