package dev.anshi.family.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterReq(
        @NotBlank @Pattern(regexp = "[a-zA-Z0-9_]{4,32}", message = "用户名须为 4-32 位字母/数字/下划线") String username,
        @NotBlank @Size(min = 6, max = 64, message = "密码长度 6-64") String password) {
}
