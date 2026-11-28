package dev.anshi.dose;

import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.po.DoseRecordPO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Set;

/**
 * 快通道调度器：弹出 ZSET 中到期的任务（score ≤ 当前 Clock 时刻）。
 * 认领 = ZREM 返回 1（多实例并发只有一家抢到）→ 执行 → 执行前再查状态，天然幂等。
 * 注意：比较基准是注入的 Clock——虚拟时钟模式下"时间旅行"立即生效，无需等待真实时间。
 * @Scheduled 触发在 config.SchedulerTriggers（测试可用 anshi.scheduler.enabled=false 关闭）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DelayQueueTicker {

    private final StringRedisTemplate redis;
    private final DoseRecordMapper doseRecordMapper;
    private final DoseTaskExecutor executor;
    private final Clock clock;

    /** @return 认领并执行的任务数。 */
    public int runOnce() {
        long nowMs = clock.instant().toEpochMilli();
        Set<String> due = redis.opsForZSet().rangeByScore(TaskRegistrar.KEY, 0, nowMs, 0, 200);
        if (due == null || due.isEmpty()) {
            return 0;
        }
        int executed = 0;
        for (String member : due) {
            // ZREM 返回 Long（删除条数），不是 Boolean——用 Long 判定才拿得到"认领成功"
            Long claimed = redis.opsForZSet().remove(TaskRegistrar.KEY, member);
            if (claimed != null && claimed > 0) {
                try {
                    execute(member);
                    executed++;
                } catch (Exception e) {
                    // 单任务失败不拖垮整批；对账 Job 会兜底补动作
                    log.error("延迟任务执行失败: {}", member, e);
                }
            }
        }
        return executed;
    }

    private void execute(String member) {
        // d:{doseId}:{kind}:{fireEpochMs}
        String[] parts = member.split(":");
        long doseId = Long.parseLong(parts[1]);
        dev.anshi.dose.model.TaskKind kind = dev.anshi.dose.model.TaskKind.valueOf(parts[2]);
        DoseRecordPO dose = doseRecordMapper.selectById(doseId);
        if (dose == null) {
            log.warn("任务指向的 dose 不存在: {}", member);
            return;
        }
        switch (kind) {
            case REMIND -> executor.remind(dose);
            case RE_REMIND -> executor.reRemind(dose);
            case ESCALATE -> executor.escalate(dose);
            case MISS -> executor.flipMiss(dose);
        }
    }
}
