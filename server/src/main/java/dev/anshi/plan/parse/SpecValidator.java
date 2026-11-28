package dev.anshi.plan.parse;

import dev.anshi.plan.SpecError;
import dev.anshi.plan.model.Course;
import dev.anshi.plan.model.Freq;
import dev.anshi.plan.model.MissPolicy;
import dev.anshi.plan.model.ScheduleSpec;
import dev.anshi.plan.model.TaperAction;
import dev.anshi.plan.model.TaperPhase;
import dev.anshi.plan.model.TimePoint;
import dev.anshi.plan.model.TimeSlot;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 解析期静态校验（PLAN-DSL §7 第 1-4 条）：非法 spec 拒绝入库。
 * 返回字段级错误列表（空 = 合法）；dry-run（第 5 条）由 PlanEngine.dryRun 承担。
 */
public final class SpecValidator {

    public static final int MAX_TIMES = 4;
    public static final int MIN_EVERY_N = 2;
    public static final int MAX_EVERY_N = 14;
    public static final int MAX_TAPER_DATES = 10;

    private SpecValidator() {
    }

    public static List<SpecError> validate(ScheduleSpec spec, LocalDate anchorDate) {
        List<SpecError> errors = new ArrayList<>();
        if (anchorDate == null) {
            errors.add(new SpecError("anchorDate", "锚定日必填"));
            return errors;
        }
        validateFreq(spec, anchorDate, errors);
        validateTimes(spec, errors);
        validateMissPolicy(spec, errors);
        validateDoseText(spec, errors);
        long courseLen = validateCourse(spec, anchorDate, errors);
        validateTaper(spec, courseLen, errors);
        return errors;
    }

    private static void validateFreq(ScheduleSpec spec, LocalDate anchor, List<SpecError> errors) {
        Freq freq = spec.freq();
        if (freq == null || freq.type() == null) {
            errors.add(new SpecError("freq.type", "频次类型必填（DAILY/WEEKLY/EVERY_N_DAYS/SINGLE）"));
            return;
        }
        switch (freq.type()) {
            case DAILY -> {
                if (freq.perDay() != null && (freq.perDay() < 1 || freq.perDay() > 3)) {
                    errors.add(new SpecError("freq.perDay", "DAILY 每天 1-3 次"));
                }
            }
            case WEEKLY -> {
                if (freq.days() == null || freq.days().isEmpty()) {
                    errors.add(new SpecError("freq.days", "WEEKLY 必须指定星期（1-7，ISO：周一=1，周日=7）"));
                } else if (freq.days().stream().anyMatch(x -> x == null || x < 1 || x > 7)) {
                    errors.add(new SpecError("freq.days", "星期取值必须 ∈ 1-7（ISO：周一=1，周日=7）"));
                }
            }
            case EVERY_N_DAYS -> {
                if (freq.n() == null || freq.n() < MIN_EVERY_N || freq.n() > MAX_EVERY_N) {
                    errors.add(new SpecError("freq.n", "EVERY_N_DAYS.n 必须 ∈ [2, 14]"));
                }
            }
            case SINGLE -> {
                if (freq.dates() == null || freq.dates().isEmpty()) {
                    errors.add(new SpecError("freq.dates", "SINGLE 必须指定日期"));
                } else if (freq.dates().size() > MAX_TAPER_DATES) {
                    errors.add(new SpecError("freq.dates", "SINGLE 日期最多 " + MAX_TAPER_DATES + " 个"));
                } else if (freq.dates().stream().anyMatch(d -> d == null || d.isBefore(anchor))) {
                    errors.add(new SpecError("freq.dates", "SINGLE 日期不能早于锚定日"));
                }
            }
        }
    }

    private static void validateTimes(ScheduleSpec spec, List<SpecError> errors) {
        List<TimePoint> times = spec.times();
        if (times == null || times.isEmpty()) {
            errors.add(new SpecError("times", "至少一个服药时点"));
            return;
        }
        if (times.size() > MAX_TIMES) {
            errors.add(new SpecError("times", "服药时点最多 " + MAX_TIMES + " 个"));
        }
        // 饭点锚定 slot 语义唯一（重复=配置错误）；FIXED 允许多个（每日两次 = fixed 08:00 + fixed 21:00）但时刻不得重复
        Set<TimeSlot> seenMealSlots = new HashSet<>();
        Set<java.time.LocalTime> seenFixedTimes = new HashSet<>();
        for (int i = 0; i < times.size(); i++) {
            TimePoint tp = times.get(i);
            String field = "times[" + i + "]";
            if (tp.slot() == null) {
                errors.add(new SpecError(field + ".slot", "时点 slot 必填"));
                continue;
            }
            switch (tp.slot()) {
                case FIXED -> {
                    if (tp.fixedTime() == null) {
                        errors.add(new SpecError(field + ".time", "fixed 时点必须给 time（如 21:00）"));
                    } else if (!seenFixedTimes.add(tp.fixedTime())) {
                        errors.add(new SpecError(field + ".time", "fixed 时点重复: " + tp.fixedTime()));
                    }
                }
                case AT_BREAKFAST, AT_LUNCH, AT_DINNER, BEFORE_BREAKFAST, BEFORE_LUNCH, BEFORE_DINNER,
                     AFTER_BREAKFAST, AFTER_LUNCH, AFTER_DINNER, BEDTIME -> {
                    if (!seenMealSlots.add(tp.slot())) {
                        errors.add(new SpecError(field + ".slot", "同 slot 重复: " + tp.slot()));
                    }
                    if (tp.slot() == TimeSlot.BEDTIME) {
                        if (tp.offsetMin() != null && Math.abs(tp.offsetMin()) > 720) {
                            errors.add(new SpecError(field + ".offset_min", "bedtime 偏移必须 ∈ [-720, 720] 分钟"));
                        }
                    } else {
                        if (tp.slot().name().startsWith("AT_") && tp.offsetMin() != null) {
                            errors.add(new SpecError(field + ".offset_min", "AT_ 时点正好在饭点，不接受偏移"));
                        } else if (tp.offsetMin() != null && (tp.offsetMin() < 0 || tp.offsetMin() > 720)) {
                            errors.add(new SpecError(field + ".offset_min", "餐点偏移必须 ∈ [0, 720] 分钟"));
                        }
                    }
                }
            }
        }
        Freq freq = spec.freq();
        if (freq != null && freq.type() == Freq.Type.DAILY && freq.perDay() != null
                && freq.perDay() != times.size()) {
            errors.add(new SpecError("freq.perDay",
                    "perDay 与 times 数量不一致（" + freq.perDay() + " ≠ " + times.size() + "）"));
        }
    }

    private static void validateMissPolicy(ScheduleSpec spec, List<SpecError> errors) {
        if (spec.missPolicy() == null) {
            errors.add(new SpecError("missPolicy", "漏服策略必填（SKIP/TAKE_ASAP/HALVE_NOTICE）"));
        } else if (spec.freq() != null && spec.freq().type() == Freq.Type.SINGLE
                && spec.missPolicy() == MissPolicy.TAKE_ASAP) {
            errors.add(new SpecError("missPolicy", "一次性用药（SINGLE）禁用 TAKE_ASAP"));
        }
    }

    private static void validateDoseText(ScheduleSpec spec, List<SpecError> errors) {
        if (spec.doseText() == null || spec.doseText().isBlank()) {
            errors.add(new SpecError("doseText", "剂量展示文本必填"));
        } else if (spec.doseText().length() > 128) {
            errors.add(new SpecError("doseText", "剂量文本 ≤ 128 字"));
        }
    }

    /** @return 疗程长度（天）；开放疗程返回 -1。 */
    private static long validateCourse(ScheduleSpec spec, LocalDate anchor, List<SpecError> errors) {
        Course course = spec.course();
        if (course == null || (course.until() == null && course.days() == null)) {
            return -1;
        }
        if (course.until() != null && course.until().isBefore(anchor)) {
            errors.add(new SpecError("course.until", "疗程截止不能早于锚定日"));
        }
        if (course.days() != null && course.days() < 1) {
            errors.add(new SpecError("course.days", "疗程天数 ≥ 1"));
        }
        if (course.days() != null) {
            return course.days();
        }
        return course.until() == null ? -1 : ChronoUnit.DAYS.between(anchor, course.until()) + 1;
    }

    private static void validateTaper(ScheduleSpec spec, long courseLen, List<SpecError> errors) {
        List<TaperPhase> taper = spec.taper();
        if (taper == null || taper.isEmpty()) {
            return;
        }
        boolean terminalSeen = false;
        long sum = 0;
        for (int i = 0; i < taper.size(); i++) {
            TaperPhase p = taper.get(i);
            String field = "taper[" + i + "]";
            boolean terminal = isTerminal(p);
            if (terminalSeen) {
                errors.add(new SpecError(field, "收尾段之后不能再有阶段"));
                return;
            }
            if (terminal) {
                terminalSeen = true;
                continue;
            }
            if (p.forDays() == null || p.forDays() < 1) {
                errors.add(new SpecError(field + ".for_days", "非收尾段必须给 for_days ≥ 1"));
            } else {
                sum += p.forDays();
            }
            if (p.doseText() == null || p.doseText().isBlank()) {
                errors.add(new SpecError(field + ".doseText", "非收尾段必须给 doseText"));
            }
        }
        if (!terminalSeen) {
            errors.add(new SpecError("taper", "递减表必须以 STOP_WITH_NOTICE / end 收尾"));
        }
        if (courseLen >= 0 && sum > courseLen) {
            errors.add(new SpecError("taper", "递减周期之和（" + sum + " 天）超过疗程长度（" + courseLen + " 天）"));
        }
    }

    public static boolean isTerminal(TaperPhase phase) {
        return Boolean.TRUE.equals(phase.end()) || phase.action() == TaperAction.STOP_WITH_NOTICE;
    }
}
