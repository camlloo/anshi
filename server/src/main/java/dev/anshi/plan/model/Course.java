package dev.anshi.plan.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;

/** 疗程：until 日期截止 或 days=锚定日起 N 天；两者都给取更早者。 */
public record Course(
        @JsonProperty("until") LocalDate until,
        @JsonProperty("days") Integer days) {
}
