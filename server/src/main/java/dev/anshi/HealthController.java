package dev.anshi;

import dev.anshi.common.Result;
import dev.anshi.config.VirtualClock;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDateTime;

/** M0 验收探针：UP + 当前时钟模式/时间（virtual 模式下可直接看到"时间旅行"效果）。 */
@Tag(name = "health", description = "健康探针")
@RestController
public class HealthController {

    private final Clock clock;

    public HealthController(Clock clock) {
        this.clock = clock;
    }

    public record HealthView(String status, String clockMode, LocalDateTime now) {
    }

    @Operation(summary = "健康探针：状态 + 时钟模式 + 当前时间")
    @GetMapping("/api/health")
    public Result<HealthView> health() {
        String mode = clock instanceof VirtualClock ? "virtual" : "system";
        return Result.ok(new HealthView("UP", mode, LocalDateTime.now(clock)));
    }
}
