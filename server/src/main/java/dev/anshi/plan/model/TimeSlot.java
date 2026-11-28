package dev.anshi.plan.model;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 时间锚定（PLAN-DSL §3）：饭点类锚定到该长辈的饭点时钟（t_elder.meal_clock），
 * 锚点解析在"展开日"进行——改饭点只影响未展开的天，已生成 dose 不动。
 * JSON 取 snake_case（after_breakfast），@JsonProperty 显式指定以支持反序列化。
 */
public enum TimeSlot {
    @JsonProperty("at_breakfast") AT_BREAKFAST,
    @JsonProperty("before_breakfast") BEFORE_BREAKFAST,
    @JsonProperty("after_breakfast") AFTER_BREAKFAST,
    @JsonProperty("at_lunch") AT_LUNCH,
    @JsonProperty("before_lunch") BEFORE_LUNCH,
    @JsonProperty("after_lunch") AFTER_LUNCH,
    @JsonProperty("at_dinner") AT_DINNER,
    @JsonProperty("before_dinner") BEFORE_DINNER,
    @JsonProperty("after_dinner") AFTER_DINNER,
    @JsonProperty("bedtime") BEDTIME,
    @JsonProperty("fixed") FIXED
}
