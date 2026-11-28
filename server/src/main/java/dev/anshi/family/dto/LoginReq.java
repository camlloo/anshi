package dev.anshi.family.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginReq(
        @NotBlank String username,
        @NotBlank @Size(max = 64) String password) {
}
