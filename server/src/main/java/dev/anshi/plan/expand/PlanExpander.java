package dev.anshi.plan.expand;

import dev.anshi.plan.SpecError;
import dev.anshi.plan.InvalidSpecException;
import dev.anshi.plan.parse.SpecValidator;
import dev.anshi.plan.model.ExpansionResult;
import dev.anshi.plan.model.MealClock;
import dev.anshi.plan.model.PlannedDose;
import dev.anshi.plan.model.ScheduleSpec;
import dev.anshi.plan.model.TaperPhase;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Comparator;

/**
 * 展开引擎（PLAN-DSL §6）：输入 (spec, anchorDate, from, to, mealClock) 输出服药时点序列。
 * 纯函数：同一输入重算结果恒等（幂等测试钉死）。
 * 疗程/递减越界即 break（后面全停）；同药同时点碰撞去重并进告警（规则错误信号）。
 */
public final class PlanExpander {

    private PlanExpander() {
    }

    public static ExpansionResult expand(ScheduleSpec spec, LocalDate anchorDate,
                                         LocalDate from, LocalDate to, MealClock mealClock) {
        List<SpecError> errors = SpecValidator.validate(spec, anchorDate);
        if (!errors.isEmpty()) {
            throw new InvalidSpecException(errors);
        }
        LocalDate courseEnd = courseEnd(spec, anchorDate);
        LocalDate taperBoundary = taperBoundary(spec, anchorDate);

        List<PlannedDose> raw = new ArrayList<>();
        LocalDate d = from.isBefore(anchorDate) ? anchorDate : from;
        while (!d.isAfter(to)) {
            if (courseEnd != null && d.isAfter(courseEnd)) {
                break;
            }
            if (spec.freq().matches(d, anchorDate)) {
                for (var tp : spec.times()) {
                    raw.add(new PlannedDose(AnchorResolver.resolve(d, tp, mealClock),
                            doseTextFor(spec, anchorDate, d), spec.missPolicy()));
                }
            }
            d = d.plusDays(1);
        }

        LinkedHashMap<LocalDateTime, PlannedDose> byTime = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        for (PlannedDose dose : raw) {
            PlannedDose prev = byTime.putIfAbsent(dose.plannedAt(), dose);
            if (prev != null) {
                warnings.add("同时刻时点碰撞已去重: " + dose.plannedAt()
                        + "（同药同时点通常是 times 配置错误，请检查）");
            }
        }
        List<PlannedDose> doses = byTime.values().stream()
                .sorted(Comparator.comparing(PlannedDose::plannedAt))
                .toList();

        List<LocalDate> courseEndDates = new ArrayList<>();
        if (taperBoundary != null && !taperBoundary.isBefore(anchorDate) && !taperBoundary.isAfter(to)) {
            courseEndDates.add(taperBoundary);
        }
        return new ExpansionResult(doses, List.copyOf(warnings), List.copyOf(courseEndDates));
    }

    /** 疗程末日（含）：min(until, anchor+days-1, taper 收尾前一天)；开放疗程返回 null。 */
    static LocalDate courseEnd(ScheduleSpec spec, LocalDate anchor) {
        LocalDate end = null;
        if (spec.course() != null) {
            if (spec.course().until() != null) {
                end = spec.course().until();
            }
            if (spec.course().days() != null) {
                LocalDate byDays = anchor.plusDays(spec.course().days() - 1L);
                end = end == null ? byDays : min(end, byDays);
            }
        }
        LocalDate boundary = taperBoundary(spec, anchor);
        if (boundary != null) {
            end = end == null ? boundary.minusDays(1) : min(end, boundary.minusDays(1));
        }
        return end;
    }

    /** 递减收尾边界日（当天起不再产药）：anchor + 非收尾段天数之和；无 taper 返回 null。 */
    static LocalDate taperBoundary(ScheduleSpec spec, LocalDate anchor) {
        if (spec.taper() == null) {
            return null;
        }
        long sum = 0;
        for (TaperPhase p : spec.taper()) {
            if (SpecValidator.isTerminal(p)) {
                break;
            }
            sum += p.forDays() == null ? 0 : p.forDays();
        }
        return anchor.plusDays(sum);
    }

    /** 当日剂量展示文本：taper 命中段 doseText，否则 spec 顶层 doseText。 */
    static String doseTextFor(ScheduleSpec spec, LocalDate anchor, LocalDate d) {
        if (spec.taper() == null) {
            return spec.doseText();
        }
        int offset = 0;
        for (TaperPhase p : spec.taper()) {
            if (SpecValidator.isTerminal(p)) {
                break;
            }
            LocalDate segStart = anchor.plusDays(offset);
            LocalDate segEnd = anchor.plusDays(offset + p.forDays());
            if (!d.isBefore(segStart) && d.isBefore(segEnd)) {
                return p.doseText();
            }
            offset += p.forDays();
        }
        return spec.doseText();
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
