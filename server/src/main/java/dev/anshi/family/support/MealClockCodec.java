package dev.anshi.family.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.anshi.plan.model.MealClock;

import java.time.LocalTime;
import java.util.Map;

/**
 * t_elder.meal_clock JSON → plan 域 MealClock。
 * 缺省值：早 07:30 / 午 12:00 / 晚 18:30 / 睡 22:00（PLAN-DSL §3）。
 */
public final class MealClockCodec {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private MealClockCodec() {
    }

    public static MealClock from(String mealClockJson, LocalTime bedtime) {
        LocalTime breakfast = MealClock.DEFAULT_BREAKFAST;
        LocalTime lunch = MealClock.DEFAULT_LUNCH;
        LocalTime dinner = MealClock.DEFAULT_DINNER;
        if (mealClockJson != null && !mealClockJson.isBlank()) {
            try {
                Map<String, String> map = MAPPER.readValue(mealClockJson, new com.fasterxml.jackson.core.type.TypeReference<>() {
                });
                breakfast = parseTime(map.get("breakfast"), breakfast);
                lunch = parseTime(map.get("lunch"), lunch);
                dinner = parseTime(map.get("dinner"), dinner);
            } catch (Exception e) {
                throw new IllegalArgumentException("meal_clock JSON 非法: " + mealClockJson, e);
            }
        }
        return new MealClock(breakfast, lunch, dinner,
                bedtime == null ? MealClock.DEFAULT_BEDTIME : bedtime);
    }

    private static LocalTime parseTime(String value, LocalTime fallback) {
        return value == null || value.isBlank() ? fallback : LocalTime.parse(value);
    }
}
