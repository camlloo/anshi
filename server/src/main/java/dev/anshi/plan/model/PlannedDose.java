package dev.anshi.plan.model;

import java.time.LocalDateTime;

/** 展开产物：一颗待服药。doseText/missPolicy 是物化时的快照（taper 分段每天文本可能不同）。 */
public record PlannedDose(LocalDateTime plannedAt, String doseText, MissPolicy missPolicy) {
}
