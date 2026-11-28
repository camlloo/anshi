package dev.anshi.plan;

import dev.anshi.plan.model.ExpansionResult;
import dev.anshi.plan.model.MealClock;
import dev.anshi.plan.model.ScheduleSpec;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 解析 + 静态校验 + dry-run（PLAN-DSL §7 第 1-5 条）。 */
class PlanEngineTest {

    private static final LocalDate ANCHOR = LocalDate.of(2026, 1, 31);
    private static final MealClock MEALS = MealClock.defaults();

    private static final String FIXED_8 = """
            {"freq":{"type":"DAILY"},
             "times":[{"slot":"fixed","time":"08:00"}],
             "missPolicy":"SKIP","doseText":"1 片"}""";

    // ---- 解析 ----

    @Test
    void parseRoundTripIsLossless() {
        String json = """
                {"freq":{"type":"WEEKLY","days":[2,4,6]},
                 "times":[{"slot":"after_breakfast","offset_min":30},{"slot":"bedtime","offset_min":-60}],
                 "course":{"until":"2026-12-31"},
                 "missPolicy":"TAKE_ASAP",
                 "doseText":"1 片（25mg）"}""";
        ScheduleSpec spec = PlanEngine.parse(json);
        assertEquals("1 片（25mg）", spec.doseText());
        assertEquals(java.util.List.of(2, 4, 6), spec.freq().days());

        ScheduleSpec reparsed = PlanEngine.parse(PlanEngine.toJson(spec));
        assertEquals(spec, reparsed);
    }

    @Test
    void unknownFieldRejected() {
        String json = """
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"SKIP","doseText":"1 片","typoField":1}""";
        InvalidSpecException e = assertThrows(InvalidSpecException.class, () -> PlanEngine.parse(json));
        assertEquals("spec", e.getErrors().get(0).field());
    }

    @Test
    void malformedJsonRejected() {
        InvalidSpecException e = assertThrows(InvalidSpecException.class,
                () -> PlanEngine.parse("{\"freq\": "));
        assertEquals("spec", e.getErrors().get(0).field());
    }

    // ---- 静态校验：字段级错误（§7 第 1-4 条）----

    @Test
    void weeklyDaysEmptyRejected() {
        assertFieldError("""
                {"freq":{"type":"WEEKLY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"SKIP","doseText":"x"}""", "freq.days");
    }

    @Test
    void weeklyDayOutOfRangeRejected() {
        assertFieldError(FIXED_8.replace("\"type\":\"DAILY\"", "\"type\":\"WEEKLY\",\"days\":[8]"),
                "freq.days");
    }

    @Test
    void everyNBelow2Rejected() {
        assertFieldError(FIXED_8.replace("\"type\":\"DAILY\"", "\"type\":\"EVERY_N_DAYS\",\"n\":1"),
                "freq.n");
    }

    @Test
    void everyNAbove14Rejected() {
        assertFieldError(FIXED_8.replace("\"type\":\"DAILY\"", "\"type\":\"EVERY_N_DAYS\",\"n\":15"),
                "freq.n");
    }

    @Test
    void timesEmptyRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[],
                 "missPolicy":"SKIP","doseText":"x"}""", "times");
    }

    @Test
    void duplicateMealSlotRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"after_breakfast"},{"slot":"after_breakfast","offset_min":60}],
                 "missPolicy":"SKIP","doseText":"x"}""", "times[1].slot");
    }

    @Test
    void duplicateFixedTimeRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"},{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"SKIP","doseText":"x"}""", "times[1].time");
    }

    @Test
    void multipleFixedTimesAllowedForTwiceDaily() {
        // "每日两次"的自然表达：两个不同时刻的 fixed（SINGLE 同理，术前一日 3 次）
        var errors = PlanEngine.validate(PlanEngine.parse("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"},{"slot":"fixed","time":"21:00"}],
                 "missPolicy":"SKIP","doseText":"x"}"""), ANCHOR);
        assertTrue(errors.isEmpty(), "两个不同 fixed 时点应合法，实际: " + errors);
    }

    @Test
    void fixedWithoutTimeRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed"}],
                 "missPolicy":"SKIP","doseText":"x"}""", "times[0].time");
    }

    @Test
    void atSlotWithOffsetRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"at_breakfast","offset_min":15}],
                 "missPolicy":"SKIP","doseText":"x"}""", "times[0].offset_min");
    }

    @Test
    void courseUntilBeforeAnchorRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "course":{"until":"2026-01-30"},
                 "missPolicy":"SKIP","doseText":"x"}""", "course.until");
    }

    @Test
    void taperSumExceedingCourseRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "course":{"days":7},
                 "taper":[{"for_days":7,"doseText":"20mg"},{"for_days":7,"doseText":"10mg"},{"end":true}],
                 "missPolicy":"SKIP","doseText":"x"}""", "taper");
    }

    @Test
    void taperWithoutTerminalRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "taper":[{"for_days":7,"doseText":"20mg"}],
                 "missPolicy":"SKIP","doseText":"x"}""", "taper");
    }

    @Test
    void singleWithTakeAsapRejected() {
        assertFieldError("""
                {"freq":{"type":"SINGLE","dates":["2026-02-02"]},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"TAKE_ASAP","doseText":"x"}""", "missPolicy");
    }

    @Test
    void missPolicyMissingRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "doseText":"x"}""", "missPolicy");
    }

    @Test
    void doseTextBlankRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"SKIP","doseText":"  "}""", "doseText");
    }

    @Test
    void singleDateBeforeAnchorRejected() {
        assertFieldError("""
                {"freq":{"type":"SINGLE","dates":["2026-01-01"]},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"SKIP","doseText":"x"}""", "freq.dates");
    }

    @Test
    void perDayMismatchRejected() {
        assertFieldError("""
                {"freq":{"type":"DAILY","perDay":2},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "missPolicy":"SKIP","doseText":"x"}""", "freq.perDay");
    }

    // ---- dry-run（§7 第 5 条：空展开=拒绝）----

    @Test
    void dryRunEmptyThrows() {
        // SINGLE 日期落在 1 天疗程之外：静态校验拦不住（日期≥锚定日合法），dry-run 兜住 → 2102
        String json = """
                {"freq":{"type":"SINGLE","dates":["2026-02-10"]},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "course":{"days":1},
                 "missPolicy":"SKIP","doseText":"术前 1 片"}""";
        assertThrows(DryRunEmptyException.class,
                () -> PlanEngine.dryRun(PlanEngine.parse(json), ANCHOR, MEALS));
    }

    @Test
    void dryRunHappyForDaily() {
        ExpansionResult r = PlanEngine.dryRun(PlanEngine.parse(FIXED_8), ANCHOR, MEALS);
        assertEquals(PlanEngine.HORIZON_DAYS, r.doses().size());
    }

    private void assertFieldError(String json, String field) {
        var errors = PlanEngine.validate(PlanEngine.parse(json), ANCHOR);
        assertTrue(errors.stream().anyMatch(e -> e.field().equals(field)),
                "期望字段错误 " + field + "，实际: " + errors);
    }
}
