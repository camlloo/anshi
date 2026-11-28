package dev.anshi.dose;

import dev.anshi.config.ClockConfig;
import dev.anshi.dose.model.TaskKind;
import dev.anshi.plan.model.MissPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 延迟任务注册器（快通道）：member="d:{doseId}:{kind}:{fireEpochMs}"，score=触发时刻毫秒。
 * member 携带触发时刻 → 重复注册（ZADD 同 member 同 score）天然幂等，对账重挂安全。
 */
@Component
@RequiredArgsConstructor
public class TaskRegistrar {

    public static final String KEY = "anshi:dose:delayed";

    private final StringRedisTemplate redis;

    public void registerFor(Long doseId, LocalDateTime plannedAt, MissPolicy policy) {
        int deadline = policy.deadlineMin();
        add(doseId, TaskKind.REMIND, plannedAt);
        if (deadline > 30) {
            add(doseId, TaskKind.RE_REMIND, plannedAt.plusMinutes(30));
        }
        if (deadline > 120) {
            add(doseId, TaskKind.ESCALATE, plannedAt.plusMinutes(120));
        }
        add(doseId, TaskKind.MISS, plannedAt.plusMinutes(deadline));
    }

    public void add(Long doseId, TaskKind kind, LocalDateTime fireAt) {
        long score = fireAt.atZone(ClockConfig.ZONE).toInstant().toEpochMilli();
        String member = "d:%d:%s:%d".formatted(doseId, kind.name(), score);
        redis.opsForZSet().add(KEY, member, score);
    }
}
