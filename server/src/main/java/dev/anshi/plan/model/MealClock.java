package dev.anshi.plan.model;

import java.time.LocalTime;

/**
 * 长辈饭点时钟（t_elder.meal_clock JSON + bedtime 列）的域投影。
 * 由持久层转换而来（family/MealClockCodec），plan 包内直接使用。
 */
public record MealClock(LocalTime breakfast, LocalTime lunch, LocalTime dinner, LocalTime bedtime) {

    public static final LocalTime DEFAULT_BREAKFAST = LocalTime.of(7, 30);
    public static final LocalTime DEFAULT_LUNCH = LocalTime.of(12, 0);
    public static final LocalTime DEFAULT_DINNER = LocalTime.of(18, 30);
    public static final LocalTime DEFAULT_BEDTIME = LocalTime.of(22, 0);

    public static MealClock defaults() {
        return new MealClock(DEFAULT_BREAKFAST, DEFAULT_LUNCH, DEFAULT_DINNER, DEFAULT_BEDTIME);
    }
}
