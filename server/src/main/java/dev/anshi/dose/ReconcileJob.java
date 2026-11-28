package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.dose.model.DoseStatus;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.plan.PlanEngine;
import dev.anshi.plan.model.MissPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 慢通道对账 Job（I-3 "不丢"的兜底）：
 * 1. 过期仍 PENDING 的 dose（近 24h）→ 按时点直接补齐动作（remind/reremind/miss），dedup 保证不重；
 * 2. 未来窗口的 PENDING dose → 重新注册延迟任务（ZADD 幂等，覆盖 Redis 丢失/重启场景）。
 * Redis ZSET（快，秒级）+ 本扫描（慢，5 分钟级）构成双通道。
 * @Scheduled 触发在 config.SchedulerTriggers。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconcileJob {

    public static final int LOOKBACK_HOURS = 24;

    private final DoseRecordMapper doseRecordMapper;
    private final TaskRegistrar taskRegistrar;
    private final DoseTaskExecutor executor;
    private final Clock clock;

    public int runOnce() {
        LocalDateTime now = LocalDateTime.now(clock);
        int actions = reconcileOverdue(now);
        reRegisterFuture(now);
        return actions;
    }

    /** 近 LOOKBACK_HOURS 内、时点已过仍 PENDING 的 dose：按当前时刻补齐本该发生的动作。 */
    private int reconcileOverdue(LocalDateTime now) {
        List<DoseRecordPO> overdue = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .ge(DoseRecordPO::getPlannedAt, now.minusHours(LOOKBACK_HOURS))
                .lt(DoseRecordPO::getPlannedAt, now));
        int actions = 0;
        for (DoseRecordPO dose : overdue) {
            int deadline = MissPolicy.valueOf(dose.getMissPolicy()).deadlineMin();
            LocalDateTime planned = dose.getPlannedAt();
            if (!now.isBefore(planned.plusMinutes(deadline))) {
                // 已过死线：直接记漏服（CAS，快慢通道并发也只成功一次）
                if (executor.flipMiss(dose)) {
                    actions++;
                }
            } else {
                // 未过死线：补提交提醒/再催（dedup_key 幂等，已发过自动跳过）
                executor.remind(dose);
                if (deadline > 30 && !now.isBefore(planned.plusMinutes(30))) {
                    executor.reRemind(dose);
                }
            }
        }
        return actions;
    }

    /** 回看区间内全部 PENDING dose 的延迟任务重挂（含已过时点的——其未来时点如 T+2h 升级仍需快通道接管；ZADD 同 member 幂等）。 */
    private void reRegisterFuture(LocalDateTime now) {
        List<DoseRecordPO> upcoming = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .ge(DoseRecordPO::getPlannedAt, now.minusHours(LOOKBACK_HOURS))
                .le(DoseRecordPO::getPlannedAt, now.plusDays(PlanEngine.HORIZON_DAYS)));
        for (DoseRecordPO dose : upcoming) {
            taskRegistrar.registerFor(dose.getId(), dose.getPlannedAt(),
                    MissPolicy.valueOf(dose.getMissPolicy()));
        }
    }
}
