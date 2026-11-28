package dev.anshi.family.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;

/** 长辈档案请求/视图（API.md family 段）。 */
public final class ElderDto {

    private ElderDto() {
    }

    /** meal_clock 饭点时钟（HH:mm）。 */
    public record MealClockReq(String breakfast, String lunch, String dinner) {
    }

    public record CreateReq(
            @NotBlank @Size(max = 32) String name,
            LocalDate birthday,
            MealClockReq mealClock,
            LocalTime bedtime) {
    }

    public record UpdateReq(
            @Size(max = 32) String name,
            LocalDate birthday,
            MealClockReq mealClock,
            LocalTime bedtime) {
    }

    public record InviteReq(@NotBlank @Size(max = 20) String phone) {
    }

    public record ElderView(Long id, String name, LocalDate birthday,
                            Map<String, String> mealClock, LocalTime bedtime, String role) {
    }
}
