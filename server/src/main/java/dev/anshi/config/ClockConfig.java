package dev.anshi.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 全局唯一 Clock Bean：业务代码一律注入 Clock 取当前时间，禁止直接 LocalDateTime.now()（I-3）。
 * anshi.clock.mode=system（默认，真实时间）｜ virtual（虚拟时钟，从 anshi.clock.virtual-start 起步，可拨动）。
 */
@Configuration
public class ClockConfig {

    /** 全项目统一时区：饭点/锚点解析都在上海时间上进行。 */
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Bean
    public Clock clock(@Value("${anshi.clock.mode:system}") String mode,
                       @Value("${anshi.clock.virtual-start:2026-01-01T08:00:00}") String virtualStart) {
        if ("virtual".equalsIgnoreCase(mode)) {
            Instant start = LocalDateTime.parse(virtualStart).atZone(ZONE).toInstant();
            return new VirtualClock(start, ZONE);
        }
        return Clock.system(ZONE);
    }
}
