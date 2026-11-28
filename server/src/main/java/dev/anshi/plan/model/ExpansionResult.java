package dev.anshi.plan.model;

import java.time.LocalDate;
import java.util.List;

/** 展开结果：doses 已去重排序；warnings 为同药同时点碰撞等告警；courseEndDates 为 STOP_WITH_NOTICE 边界。 */
public record ExpansionResult(List<PlannedDose> doses, List<String> warnings, List<LocalDate> courseEndDates) {
}
