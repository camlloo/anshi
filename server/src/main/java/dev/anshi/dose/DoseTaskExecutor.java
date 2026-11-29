package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import dev.anshi.dose.model.Actor;
import dev.anshi.dose.model.DoseStatus;
import dev.anshi.dose.model.DoseStateMachine;
import dev.anshi.notify.DoseEventStream;
import dev.anshi.notify.Json;
import dev.anshi.notify.NotifyService;
import dev.anshi.persistence.mapper.DoseEventMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.FamilyMemberMapper;
import dev.anshi.persistence.po.DoseEventPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.FamilyMemberPO;
import dev.anshi.plan.model.MissPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 延迟任务的实际动作（快通道 Ticker 与慢通道对账 Job 共用）。
 * 每个动作先确认 dose 仍 PENDING（CAS/条件更新）→ 状态机语义 → 审计留痕 → 通知（dedup 幂等）→ SSE。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DoseTaskExecutor {

    private final DoseRecordMapper doseRecordMapper;
    private final DoseEventMapper doseEventMapper;
    private final FamilyMemberMapper familyMemberMapper;
    private final NotifyService notifyService;
    private final DoseEventStream eventStream;
    private final Clock clock;

    /** T0 提醒长辈。 */
    public void remind(DoseRecordPO dose) {
        if (!isPending(dose.getId())) {
            return;
        }
        notifyService.submit("dose:remind:" + dose.getId(), dose.getElderId(), "INAPP",
                "DOSE_REMIND", "DOSE", dose.getId(), Map.of("to", "ELDER"));
    }

    /** T+30min 再催（stage→1）。若 dose 当前策略已无再催阶段（如变更链后旧任务残留），按当前策略跳过。 */
    public void reRemind(DoseRecordPO dose) {
        if (!isPending(dose.getId())) {
            return;
        }
        if (MissPolicy.valueOf(dose.getMissPolicy()).deadlineMin() <= 30) {
            return;
        }
        notifyService.submit("dose:reremind:" + dose.getId(), dose.getElderId(), "INAPP",
                "DOSE_REMIND_AGAIN", "DOSE", dose.getId(), Map.of("to", "ELDER"));
        doseRecordMapper.update(null, new LambdaUpdateWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getId, dose.getId())
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .set(DoseRecordPO::getEscalationStage, 1));
    }

    /** T+2h 升级家人（stage→2）：每位家庭成员 INAPP + SMS 双渠道；HALVE_NOTICE 用"咨询医生"文案。 */
    public void escalate(DoseRecordPO dose) {
        if (!isPending(dose.getId())) {
            return;
        }
        MissPolicy policy = MissPolicy.valueOf(dose.getMissPolicy());
        if (policy.deadlineMin() <= 120) {
            return; // 变更链后旧任务残留守卫：当前策略无升级阶段
        }
        doseRecordMapper.update(null, new LambdaUpdateWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getId, dose.getId())
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .set(DoseRecordPO::getEscalationStage, 2));
        String template = policy == MissPolicy.HALVE_NOTICE
                ? "DOSE_CONSULT_DOCTOR" : "DOSE_ESCALATED";
        for (Long userId : familyUserIds(dose.getElderId())) {
            notifyService.submit("dose:esc:%d:%d:INAPP".formatted(dose.getId(), userId),
                    dose.getElderId(), "INAPP", template, "DOSE", dose.getId(),
                    Map.of("to", "GUARDIAN", "userId", userId));
            notifyService.submit("dose:esc:%d:%d:SMS".formatted(dose.getId(), userId),
                    dose.getElderId(), "SMS", template, "DOSE", dose.getId(),
                    Map.of("to", "GUARDIAN", "userId", userId));
        }
        eventStream.publish("dose_escalated", new DoseEventStream.DosePayload(
                dose.getId(), dose.getElderId(), DoseStatus.PENDING.name(), 2));
    }

    /** deadline 到点记 MISSED（SCHEDULER 专属迁移，CAS；由快慢通道并发触发也只成功一次）。 */
    public boolean flipMiss(DoseRecordPO dose) {
        if (!DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.MISSED, Actor.SCHEDULER)) {
            throw new IllegalStateException("状态机拒绝 MISS 迁移");
        }
        int updated = doseRecordMapper.update(null, new LambdaUpdateWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getId, dose.getId())
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .set(DoseRecordPO::getStatus, DoseStatus.MISSED.name()));
        if (updated == 0) {
            return false;
        }
        recordEvent(dose, DoseStatus.PENDING, DoseStatus.MISSED, Actor.SCHEDULER, null);
        for (Long userId : familyUserIds(dose.getElderId())) {
            notifyService.submit("dose:missed:%d:%d".formatted(dose.getId(), userId),
                    dose.getElderId(), "INAPP", "DOSE_MISSED", "DOSE", dose.getId(),
                    Map.of("to", "GUARDIAN", "userId", userId));
        }
        eventStream.publish("dose_missed", new DoseEventStream.DosePayload(
                dose.getId(), dose.getElderId(), DoseStatus.MISSED.name(), dose.getEscalationStage()));
        return true;
    }

    /** 长辈主动跳过（skip 接口调用）。 */
    public void skipGuardianNotice(DoseRecordPO dose, SkipContext ctx) {
        for (Long userId : familyUserIds(dose.getElderId())) {
            notifyService.submit("dose:skipped:%d:%d".formatted(dose.getId(), userId),
                    dose.getElderId(), "INAPP", "DOSE_SKIPPED", "DOSE", dose.getId(),
                    Map.of("to", "GUARDIAN", "userId", userId, "reason", ctx.reason()));
        }
        eventStream.publish("dose_skipped", new DoseEventStream.DosePayload(
                dose.getId(), dose.getElderId(), DoseStatus.SKIPPED.name(), dose.getEscalationStage()));
    }

    public void recordEvent(DoseRecordPO dose, DoseStatus from, DoseStatus to, Actor actor, Map<String, Object> detail) {
        DoseEventPO event = new DoseEventPO();
        event.setDoseId(dose.getId());
        event.setFromStatus(from.name());
        event.setToStatus(to.name());
        event.setActor(actor.name());
        event.setDetail(detail == null ? null : Json.write(detail));
        event.setCreatedAt(LocalDateTime.now(clock));
        doseEventMapper.insert(event);
    }

    private boolean isPending(Long doseId) {
        return doseRecordMapper.selectCount(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getId, doseId)
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())) > 0;
    }

    private List<Long> familyUserIds(Long elderId) {
        return familyMemberMapper.selectList(new LambdaQueryWrapper<FamilyMemberPO>()
                        .eq(FamilyMemberPO::getElderId, elderId))
                .stream().map(FamilyMemberPO::getUserId).toList();
    }

    public record SkipContext(String reason) {
    }
}
