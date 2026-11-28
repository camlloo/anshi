package dev.anshi.plan;

import dev.anshi.plan.expand.PlanExpander;
import dev.anshi.plan.model.ExpansionResult;
import dev.anshi.plan.model.MealClock;
import dev.anshi.plan.model.ScheduleSpec;
import dev.anshi.plan.parse.SpecParser;
import dev.anshi.plan.parse.SpecValidator;

import java.time.LocalDate;
import java.util.List;

/**
 * plan 包门面（纯域，零 Spring）：解析 → 静态校验 → dry-run / 展开。
 * 服务层（M3）在本包之上做 2101/2102 错误码翻译，本包只抛域异常。
 */
public final class PlanEngine {

    /** dry-run / 滚动窗口的"未来 N 天"。 */
    public static final int HORIZON_DAYS = 14;

    private PlanEngine() {
    }

    public static ScheduleSpec parse(String json) {
        return SpecParser.parse(json);
    }

    public static String toJson(ScheduleSpec spec) {
        return SpecParser.toJson(spec);
    }

    /** 静态校验（PLAN-DSL §7 第 1-4 条），返回字段级错误；空列表 = 合法。 */
    public static List<SpecError> validate(ScheduleSpec spec, LocalDate anchorDate) {
        return SpecValidator.validate(spec, anchorDate);
    }

    /** 展开任意区间（含首尾）。入参 spec 先做静态校验，非法抛 InvalidSpecException。 */
    public static ExpansionResult expand(ScheduleSpec spec, LocalDate anchorDate,
                                         LocalDate from, LocalDate to, MealClock mealClock) {
        return PlanExpander.expand(spec, anchorDate, from, to, mealClock);
    }

    /** 未来 14 天试算（§7 第 5 条）：空结果直接拒绝。 */
    public static ExpansionResult dryRun(ScheduleSpec spec, LocalDate anchorDate, MealClock mealClock) {
        ExpansionResult result = PlanExpander.expand(spec, anchorDate,
                anchorDate, anchorDate.plusDays(HORIZON_DAYS - 1), mealClock);
        if (result.doses().isEmpty()) {
            throw new DryRunEmptyException();
        }
        return result;
    }
}
