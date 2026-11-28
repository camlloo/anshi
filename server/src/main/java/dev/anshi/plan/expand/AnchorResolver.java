package dev.anshi.plan.expand;

import dev.anshi.plan.model.MealClock;
import dev.anshi.plan.model.TimePoint;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.LocalDate;

/**
 * 时点 → 具体时刻（PLAN-DSL §3）：饭点类锚定长辈饭点时钟；
 * BEFORE/AFTER 缺省偏移 ±30 分钟；BEDTIME 缺省 0 偏移。
 * 用 date.atTime(base).plusMinutes 计算使偏移跨午夜时自然滚到次日。
 */
public final class AnchorResolver {

    private AnchorResolver() {
    }

    public static LocalDateTime resolve(LocalDate date, TimePoint tp, MealClock mealClock) {
        LocalTime base = switch (tp.slot()) {
            case AT_BREAKFAST, BEFORE_BREAKFAST, AFTER_BREAKFAST -> mealClock.breakfast();
            case AT_LUNCH, BEFORE_LUNCH, AFTER_LUNCH -> mealClock.lunch();
            case AT_DINNER, BEFORE_DINNER, AFTER_DINNER -> mealClock.dinner();
            case BEDTIME -> mealClock.bedtime();
            case FIXED -> tp.fixedTime();
        };
        int offset = switch (tp.slot()) {
            case BEFORE_BREAKFAST, BEFORE_LUNCH, BEFORE_DINNER -> -(tp.offsetMin() == null ? 30 : tp.offsetMin());
            case AFTER_BREAKFAST, AFTER_LUNCH, AFTER_DINNER -> tp.offsetMin() == null ? 30 : tp.offsetMin();
            case BEDTIME -> tp.offsetMin() == null ? 0 : tp.offsetMin();
            default -> 0;
        };
        return date.atTime(base).plusMinutes(offset);
    }
}
