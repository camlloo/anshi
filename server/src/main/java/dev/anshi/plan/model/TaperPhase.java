package dev.anshi.plan.model;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 递减周期表的一段。非收尾段：for_days + doseText（剂量只做展示文本，规避医疗风险）；
 * 收尾段（最后一段）：end=true / action=STOP_WITH_NOTICE —— 到期生成"疗程结束"通知、方案转 EXPIRED。
 */
public record TaperPhase(
        @JsonProperty("for_days") Integer forDays,
        @JsonProperty("doseText") String doseText,
        @JsonProperty("end") Boolean end,
        @JsonProperty("action") TaperAction action) {
}
