package dev.anshi;

import dev.anshi.common.Result;
import dev.anshi.config.ClockConfig;
import dev.anshi.config.VirtualClock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * 演示/测试用时间控制器——只在 anshi.clock.mode=virtual 时存在（生产 mode=system 下整个 Bean 不装配）。
 * "奶奶剧本"端到端演示靠它拨动虚拟时钟，实现时间加速。
 */
@RestController
@ConditionalOnProperty(name = "anshi.clock.mode", havingValue = "virtual")
public class DevClockController {

    private final Clock clock;

    public DevClockController(Clock clock) {
        if (!(clock instanceof VirtualClock virtual)) {
            throw new IllegalStateException("virtual 模式下 Clock 必须是 VirtualClock");
        }
        this.clock = clock;
    }

    public record AdvanceReq(Integer minutes, String to) {
    }

    @GetMapping("/api/dev/clock")
    public Result<?> now() {
        return Result.ok(java.util.Map.of(
                "now", LocalDateTime.now(clock).toString(),
                "mode", "virtual"));
    }

    /** 拨动虚拟时钟：body {"minutes":130} 相对推进，或 {"to":"2026-01-01T12:00:00"} 直接跳转。 */
    @PostMapping("/api/dev/clock/advance")
    public Result<?> advance(@RequestBody AdvanceReq req) {
        VirtualClock virtual = (VirtualClock) clock;
        if (req.minutes() != null) {
            virtual.advance(java.time.Duration.ofMinutes(req.minutes()));
        } else if (req.to() != null) {
            virtual.setTo(LocalDateTime.parse(req.to()).atZone(ClockConfig.ZONE).toInstant());
        } else {
            throw new IllegalArgumentException("minutes 或 to 必须给一个");
        }
        return Result.ok(java.util.Map.of("now", LocalDateTime.now(clock).toString()));
    }
}
