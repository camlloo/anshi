package dev.anshi.plan.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 频次语义（PLAN-DSL §2）。核心差异点：
 * - WEEKLY.days 用 ISO 星期：周一=1，周日=7（DayOfWeek.getValue()，单测钉死）；
 * - EVERY_N_DAYS 按锚定日差值取模 dayDiff(anchor,d)%n==0，跨月自然滚动，
 *   anchor 持久化后永不隐式重锚（"隔日"≠"单号日期"）；
 * - SINGLE 术前药等一次性：指定日期列表。
 */
public record Freq(
        @JsonProperty("type") Type type,
        @JsonProperty("perDay") Integer perDay,
        @JsonProperty("days") List<Integer> days,
        @JsonProperty("n") Integer n,
        @JsonProperty("dates") List<LocalDate> dates) {

    public enum Type {DAILY, WEEKLY, EVERY_N_DAYS, SINGLE}

    /** 展开日是否命中频次（d ≥ anchor 由展开器保证）。 */
    public boolean matches(LocalDate d, LocalDate anchor) {
        return switch (type) {
            case DAILY -> true;
            case WEEKLY -> days != null && days.contains(d.getDayOfWeek().getValue());
            case EVERY_N_DAYS -> n != null && ChronoUnit.DAYS.between(anchor, d) % n == 0;
            case SINGLE -> dates != null && dates.contains(d);
        };
    }
}
