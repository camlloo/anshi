package dev.anshi.plan.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalTime;

/** 单个服药时点：slot 锚定 + 可选偏移；FIXED 直接给绝对时刻。 */
public record TimePoint(
        @JsonProperty("slot") TimeSlot slot,
        @JsonProperty("offset_min") Integer offsetMin,
        @JsonProperty("time") LocalTime fixedTime) {
}
