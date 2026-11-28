package dev.anshi.plan.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 给药方案 spec 顶层（docs/PLAN-DSL.md §1），持久化为 t_dose_plan.spec(JSON)。
 * 纯域对象：解析/校验/展开全部不依赖 Spring。
 */
public record ScheduleSpec(
        @JsonProperty("freq") Freq freq,
        @JsonProperty("times") List<TimePoint> times,
        @JsonProperty("course") Course course,
        @JsonProperty("taper") List<TaperPhase> taper,
        @JsonProperty("missPolicy") MissPolicy missPolicy,
        @JsonProperty("doseText") String doseText) {
}
