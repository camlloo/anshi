package dev.anshi.plan;

import dev.anshi.plan.model.ExpansionResult;
import dev.anshi.plan.model.MealClock;
import dev.anshi.plan.model.PlannedDose;
import dev.anshi.plan.model.ScheduleSpec;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 展开算法边界矩阵（PLAN-DSL §8 + M1 验收：跨月/跨年/闰日/anchor 在月中/幂等）。 */
class PlanExpanderTest {

    private static final MealClock MEALS = MealClock.defaults();

    private static String dailyFixed(String extraFreqParams) {
        return """
                {"freq":{"type":"%s"%s},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"SKIP","doseText":"1 片"}"""
                .formatted("DAILY", extraFreqParams);
    }

    private static List<LocalDate> dates(ExpansionResult r) {
        return r.doses().stream().map(d -> d.plannedAt().toLocalDate()).toList();
    }

    // ---- EVERY_N_DAYS：按锚定日差值取模，跨月自然滚动 ----

    @Test
    void everyNDaysAnchorOn31stRollsAcrossMonths() {
        // anchor=1-31, n=2：差值语义 → 1-31、2-2、2-4…（2-1 差值 1，不吃；与"单号日期"本质不同）
        ScheduleSpec spec = PlanEngine.parse(
                dailyFixed("").replace("\"type\":\"DAILY\"", "\"type\":\"EVERY_N_DAYS\",\"n\":2"));
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 1, 30), LocalDate.of(2026, 3, 5), MEALS);

        List<LocalDate> ds = dates(r);
        assertEquals(LocalDate.of(2026, 1, 31), ds.get(0));
        assertFalse(ds.contains(LocalDate.of(2026, 2, 1)));
        assertTrue(ds.contains(LocalDate.of(2026, 2, 2)));
        assertTrue(ds.contains(LocalDate.of(2026, 2, 28)));
        assertTrue(ds.contains(LocalDate.of(2026, 3, 2)));
        assertFalse(ds.contains(LocalDate.of(2026, 3, 3)));
    }

    @Test
    void leapYear2028EveryNDaysEatsLeapDay() {
        // 2028-2-27 起 n=2：2-29（闰日）吃，3-1 停
        ScheduleSpec spec = PlanEngine.parse(
                dailyFixed("").replace("\"type\":\"DAILY\"", "\"type\":\"EVERY_N_DAYS\",\"n\":2"));
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2028, 2, 27),
                LocalDate.of(2028, 2, 27), LocalDate.of(2028, 3, 5), MEALS);

        List<LocalDate> ds = dates(r);
        assertEquals(List.of(
                LocalDate.of(2028, 2, 27),
                LocalDate.of(2028, 2, 29),
                LocalDate.of(2028, 3, 2),
                LocalDate.of(2028, 3, 4)), ds);
    }

    // ---- WEEKLY：ISO 星期，周日=7，跨年正确 ----

    @Test
    void weeklyIsoDaysAcrossYearBoundary() {
        // 2025-12-29 周一起，WEEKLY[2,4,6]=二四六：12-30、1-1、1-3、1-6、1-8、1-10
        ScheduleSpec spec = PlanEngine.parse(dailyFixed("")
                .replace("\"type\":\"DAILY\"", "\"type\":\"WEEKLY\",\"days\":[2,4,6]"));
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2025, 12, 29),
                LocalDate.of(2025, 12, 29), LocalDate.of(2026, 1, 11), MEALS);

        assertEquals(List.of(
                LocalDate.of(2025, 12, 30),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 3),
                LocalDate.of(2026, 1, 6),
                LocalDate.of(2026, 1, 8),
                LocalDate.of(2026, 1, 10)), dates(r));
    }

    @Test
    void sundayIsSevenPerIso() {
        ScheduleSpec spec = PlanEngine.parse(dailyFixed("")
                .replace("\"type\":\"DAILY\"", "\"type\":\"WEEKLY\",\"days\":[7]"));
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 10), MEALS);
        // 2026-01-04 是周日（DayOfWeek.getValue()==7）
        assertEquals(List.of(LocalDate.of(2026, 1, 4)), dates(r));
    }

    // ---- 饭点锚定：配置生效边界 ----

    @Test
    void mealClockChangeShiftsOnlyNewExpansion() {
        // 同一 spec：换饭点 → 展开结果随新饭点走（已物化行不动由 materializer 保证，见集成测）
        ScheduleSpec spec = PlanEngine.parse("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"after_breakfast","offset_min":30}],
                 "course":{"days":60},
                 "missPolicy":"TAKE_ASAP","doseText":"1 片"}""");
        LocalDate anchor = LocalDate.of(2026, 3, 1);

        ExpansionResult oldClock = PlanEngine.expand(spec, anchor, anchor, anchor, MealClock.defaults());
        assertEquals(LocalDateTime.of(2026, 3, 1, 8, 0),
                oldClock.doses().get(0).plannedAt()); // 07:30 + 30

        MealClock later = new MealClock(LocalTime.of(8, 30),
                MealClock.DEFAULT_LUNCH, MealClock.DEFAULT_DINNER, MealClock.DEFAULT_BEDTIME);
        ExpansionResult newClock = PlanEngine.expand(spec, anchor, anchor, anchor, later);
        assertEquals(LocalDateTime.of(2026, 3, 1, 9, 0),
                newClock.doses().get(0).plannedAt());
    }

    @Test
    void defaultOffsetsAfter30Before30() {
        ScheduleSpec spec = PlanEngine.parse("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"after_breakfast"},{"slot":"before_lunch"}],
                 "missPolicy":"SKIP","doseText":"x"}""");
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2026, 3, 1),
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1), MEALS);
        assertEquals(LocalDateTime.of(2026, 3, 1, 8, 0), r.doses().get(0).plannedAt());
        assertEquals(LocalDateTime.of(2026, 3, 1, 11, 30), r.doses().get(1).plannedAt());
    }

    @Test
    void bedtimeOffsetCanRollPastMidnight() {
        ScheduleSpec spec = PlanEngine.parse("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"bedtime","offset_min":600}],
                 "missPolicy":"SKIP","doseText":"x"}""");
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2026, 3, 1),
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1), MEALS);
        // 22:00 + 600min = 次日 08:00（atTime→plusMinutes 自然滚动）
        assertEquals(LocalDateTime.of(2026, 3, 2, 8, 0), r.doses().get(0).plannedAt());
    }

    // ---- 疗程截断 ----

    @Test
    void crossYearCourseTruncation() {
        // 12-31 → 1-1 跨年 + course.days=7：12-31..1-6 共 7 天，1-7 起截断
        ScheduleSpec spec = PlanEngine.parse(dailyFixed("")
                .replace("\"doseText\":\"1 片\"", "\"doseText\":\"1 片\",\"course\":{\"days\":7}"));
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2025, 12, 31),
                LocalDate.of(2025, 12, 31), LocalDate.of(2026, 1, 31), MEALS);

        assertEquals(7, r.doses().size());
        assertEquals(LocalDate.of(2026, 1, 6), dates(r).get(6));
    }

    @Test
    void leapAnchor2028WeekliesRollNormally() {
        // 2-29 anchor + WEEKLY：2028-02-29 是周二，正常滚动 3-7、3-14
        ScheduleSpec spec = PlanEngine.parse(dailyFixed("")
                .replace("\"type\":\"DAILY\"", "\"type\":\"WEEKLY\",\"days\":[2]"));
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2028, 2, 29),
                LocalDate.of(2028, 2, 29), LocalDate.of(2028, 3, 14), MEALS);
        assertEquals(List.of(
                LocalDate.of(2028, 2, 29),
                LocalDate.of(2028, 3, 7),
                LocalDate.of(2028, 3, 14)), dates(r));

        // "非法日期=不可能"：类型系统层面直接不可表达
        assertThrows(java.time.DateTimeException.class, () -> LocalDate.of(2029, 2, 29));
    }

    // ---- taper 递减 ----

    @Test
    void taperSevenPlusSevenSwitchesDoseTextAndStopsExactlyOnce() {
        ScheduleSpec spec = PlanEngine.parse("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "taper":[{"for_days":7,"doseText":"20mg"},
                          {"for_days":7,"doseText":"10mg"},
                          {"end":true,"action":"STOP_WITH_NOTICE"}],
                 "missPolicy":"SKIP","doseText":"1 片"}""");
        LocalDate anchor = LocalDate.of(2026, 3, 1);
        ExpansionResult r = PlanEngine.expand(spec, anchor, anchor,
                anchor.plusDays(30), MEALS);

        // 剂量文本切换日精确：0-6 天 20mg，7-13 天 10mg，14 天起无药
        assertEquals(14, r.doses().size());
        r.doses().forEach(d -> {
            LocalDate date = d.plannedAt().toLocalDate();
            if (date.isBefore(anchor.plusDays(7))) {
                assertEquals("20mg", d.doseText());
            } else {
                assertEquals("10mg", d.doseText());
            }
        });
        assertEquals(LocalDateTime.of(2026, 3, 14, 8, 0),
                r.doses().get(13).plannedAt());

        // STOP_WITH_NOTICE 恰好一条，边界=第 14 天
        assertEquals(1, r.courseEndDates().size());
        assertEquals(anchor.plusDays(14), r.courseEndDates().get(0));
    }

    // ---- 去重告警 ----

    @Test
    void collisionDeduplicatedWithWarning() {
        // at_breakfast 与 after_breakfast(0) 同时解析到 07:30 → 去重 + 告警
        ScheduleSpec spec = PlanEngine.parse("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"at_breakfast"},{"slot":"after_breakfast","offset_min":0}],
                 "missPolicy":"SKIP","doseText":"x"}""");
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2026, 3, 1),
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1), MEALS);
        assertEquals(1, r.doses().size());
        assertEquals(1, r.warnings().size());
    }

    // ---- 纯度：同一输入重算恒等（幂等）----

    @Test
    void expandIsIdempotentPureFunction() {
        ScheduleSpec spec = PlanEngine.parse("""
                {"freq":{"type":"WEEKLY","days":[1,3]},
                 "times":[{"slot":"after_breakfast","offset_min":30},{"slot":"fixed","time":"21:00"}],
                 "course":{"until":"2026-06-30"},
                 "missPolicy":"HALVE_NOTICE","doseText":"半片"}""");
        LocalDate anchor = LocalDate.of(2026, 3, 1);
        LocalDate from = LocalDate.of(2026, 3, 5);
        LocalDate to = LocalDate.of(2026, 4, 20);

        ExpansionResult first = PlanEngine.expand(spec, anchor, from, to, MEALS);
        ExpansionResult second = PlanEngine.expand(spec, anchor, from, to, MEALS);
        assertEquals(first, second);
        assertFalse(first.doses().isEmpty());

        // 有序性：按 plannedAt 升序
        for (int i = 1; i < first.doses().size(); i++) {
            assertTrue(first.doses().get(i - 1).plannedAt()
                    .isBefore(first.doses().get(i).plannedAt()));
        }
    }

    // ---- SINGLE ----

    @Test
    void singleDatesExpandExactly() {
        ScheduleSpec spec = PlanEngine.parse("""
                {"freq":{"type":"SINGLE","dates":["2026-03-01","2026-03-04"]},
                 "times":[{"slot":"fixed","time":"08:00"},{"slot":"fixed","time":"21:00"}],
                 "missPolicy":"SKIP","doseText":"术前 1 片"}""");
        ExpansionResult r = PlanEngine.expand(spec, LocalDate.of(2026, 3, 1),
                LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31), MEALS);
        assertEquals(4, r.doses().size()); // 2 日期 × 2 时点
        assertEquals(LocalDateTime.of(2026, 3, 1, 8, 0), r.doses().get(0).plannedAt());
        assertEquals(LocalDateTime.of(2026, 3, 4, 21, 0), r.doses().get(3).plannedAt());
    }
}
