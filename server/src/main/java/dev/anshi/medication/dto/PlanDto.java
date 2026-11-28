package dev.anshi.medication.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 方案停药请求。 */
public final class PlanDto {

    private PlanDto() {
    }

    public record StopReq(@NotBlank @Size(max = 128) String reason) {
    }
}
