package dev.anshi.medication.intake;

/** 拍照解析草稿（I-1 第一道闸的产物）：AI 只产建议，字段可被人修订。 */
public record MedicationDraft(
        String name,
        String spec,
        String doseText,
        String usage) {
}
