package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.dose.dto.DoseDto.DoseCardView;
import dev.anshi.dose.dto.DoseDto.DoseEventView;
import dev.anshi.dose.dto.DoseDto.HistoryItem;
import dev.anshi.dose.dto.DoseDto.HistoryPage;
import dev.anshi.dose.dto.DoseDto.OperationResult;
import dev.anshi.dose.model.Actor;
import dev.anshi.dose.model.DoseStatus;
import dev.anshi.dose.model.DoseStateMachine;
import dev.anshi.dose.model.SkipReason;
import dev.anshi.notify.DoseEventStream;
import dev.anshi.notify.Json;
import dev.anshi.persistence.mapper.DoseEventMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.po.DoseEventPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.plan.model.MissPolicy;
import dev.anshi.security.JwtService.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * dose 操作面（API.md dose 段）。
 * CAS 幂等：take/skip 都是 UPDATE ... WHERE status='PENDING'，重复点击返回同一终态 + idempotent=true；
 * 状态机收口：MISSED/ESCALATED 只能调度器推进，接口层永远给不出（403 2201/STATE_ENGINE_ONLY）；
 * 长辈令牌越权：typ=ELDER 只能读写自己的 elder_id（2202）。
 */
@Service
@RequiredArgsConstructor
public class DoseService {

    private final DoseRecordMapper doseRecordMapper;
    private final DoseEventMapper doseEventMapper;
    private final DoseTaskExecutor taskExecutor;
    private final DoseEventStream eventStream;
    private final Clock clock;

    public List<DoseCardView> today(Long elderId) {
        LocalDate today = LocalDate.now(clock);
        List<DoseRecordPO> rows = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getElderId, elderId)
                .ge(DoseRecordPO::getPlannedAt, today.atStartOfDay())
                .lt(DoseRecordPO::getPlannedAt, today.plusDays(1).atStartOfDay())
                .orderByAsc(DoseRecordPO::getPlannedAt));
        return rows.stream().map(DoseService::toCard).toList();
    }

    public HistoryPage history(Long elderId, LocalDate from, LocalDate to, long page, long size) {
        Page<DoseRecordPO> result = doseRecordMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<DoseRecordPO>()
                        .eq(DoseRecordPO::getElderId, elderId)
                        .ge(DoseRecordPO::getPlannedAt, from.atStartOfDay())
                        .lt(DoseRecordPO::getPlannedAt, to.plusDays(1).atStartOfDay())
                        .orderByDesc(DoseRecordPO::getPlannedAt));
        List<Long> ids = result.getRecords().stream().map(DoseRecordPO::getId).toList();
        Map<Long, List<DoseEventPO>> eventsByDose = eventsByDose(ids);
        List<HistoryItem> items = result.getRecords().stream()
                .map(row -> new HistoryItem(row.getId(), row.getPlannedAt(), row.getDoseText(),
                        row.getStatus(), row.getEscalationStage(), row.getMissPolicy(),
                        MissPolicy.valueOf(row.getMissPolicy()).label(),
                        eventsByDose.getOrDefault(row.getId(), List.of()).stream()
                                .map(e -> new DoseEventView(e.getId(), e.getFromStatus(), e.getToStatus(),
                                        e.getActor(), e.getDetail() == null ? null : Json.read(e.getDetail()),
                                        e.getCreatedAt()))
                                .toList()))
                .toList();
        return new HistoryPage(result.getTotal(), items);
    }

    public OperationResult take(Long doseId, AuthPrincipal principal) {
        DoseRecordPO row = mustFind(doseId);
        checkScope(row, principal);
        Actor actor = actorOf(principal);
        if (!DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.TAKEN, actor)) {
            throw new BizException(ErrorCode.DOSE_ILLEGAL_TRANSITION);
        }
        int updated = doseRecordMapper.update(null, new LambdaUpdateWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getId, doseId)
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .set(DoseRecordPO::getStatus, DoseStatus.TAKEN.name())
                .set(DoseRecordPO::getTakenAt, LocalDateTime.now(clock)));
        if (updated == 0) {
            return resolveConflict(doseId, DoseStatus.TAKEN);
        }
        taskExecutor.recordEvent(row, DoseStatus.PENDING, DoseStatus.TAKEN, actor, actorContext(principal));
        eventStream.publish("dose_taken", new DoseEventStream.DosePayload(
                doseId, row.getElderId(), DoseStatus.TAKEN.name(), row.getEscalationStage()));
        return new OperationResult(doseId, DoseStatus.TAKEN.name(), false);
    }

    public OperationResult skip(Long doseId, SkipReason reason, AuthPrincipal principal) {
        DoseRecordPO row = mustFind(doseId);
        checkScope(row, principal);
        Actor actor = actorOf(principal);
        if (!DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.SKIPPED, actor)) {
            throw new BizException(ErrorCode.DOSE_ILLEGAL_TRANSITION);
        }
        int updated = doseRecordMapper.update(null, new LambdaUpdateWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getId, doseId)
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .set(DoseRecordPO::getStatus, DoseStatus.SKIPPED.name())
                .set(DoseRecordPO::getSkipReason, reason.name()));
        if (updated == 0) {
            return resolveConflict(doseId, DoseStatus.SKIPPED);
        }
        Map<String, Object> detail = actorContext(principal);
        detail.put("reason", reason.name());
        taskExecutor.recordEvent(row, DoseStatus.PENDING, DoseStatus.SKIPPED, actor, detail);
        // 通知监督者（API.md：主动跳过 → 通知监督者）
        taskExecutor.skipGuardianNotice(row, new DoseTaskExecutor.SkipContext(reason.name()));
        return new OperationResult(doseId, DoseStatus.SKIPPED.name(), false);
    }

    /** CAS 失败后的语义判定：重复点击 → 同一终态 + idempotent；其他状态 → 状态机拒绝。 */
    private OperationResult resolveConflict(Long doseId, DoseStatus attempted) {
        DoseRecordPO current = mustFind(doseId);
        DoseStatus status = DoseStatus.valueOf(current.getStatus());
        if (status == attempted) {
            return new OperationResult(doseId, status.name(), true);
        }
        throw new BizException(ErrorCode.DOSE_ILLEGAL_TRANSITION,
                "服药单当前状态为 %s，不允许 %s".formatted(status.name(), attempted.name()));
    }

    private static DoseCardView toCard(DoseRecordPO row) {
        MissPolicy policy = MissPolicy.valueOf(row.getMissPolicy());
        boolean pending = DoseStatus.PENDING.name().equals(row.getStatus());
        return new DoseCardView(row.getId(), row.getPlannedAt(), row.getDoseText(), row.getStatus(),
                row.getEscalationStage(), policy.name(), policy.label(),
                pending, pending);
    }

    private void checkScope(DoseRecordPO row, AuthPrincipal principal) {
        if (principal.isElder() && !principal.elderId().equals(row.getElderId())) {
            throw new BizException(ErrorCode.ELDER_TOKEN_CROSS_PROFILE);
        }
    }

    public void checkElderScope(Long elderId, AuthPrincipal principal) {
        if (principal.isElder() && !principal.elderId().equals(elderId)) {
            throw new BizException(ErrorCode.ELDER_TOKEN_CROSS_PROFILE);
        }
    }

    private DoseRecordPO mustFind(Long doseId) {
        DoseRecordPO row = doseRecordMapper.selectById(doseId);
        if (row == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        return row;
    }

    private Actor actorOf(AuthPrincipal principal) {
        return principal.isElder() ? Actor.ELDER : Actor.GUARDIAN;
    }

    private Map<String, Object> actorContext(AuthPrincipal principal) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("by", principal.isElder() ? "elder:" + principal.elderId()
                : "user:" + principal.userId());
        return detail;
    }

    private Map<Long, List<DoseEventPO>> eventsByDose(List<Long> doseIds) {
        if (doseIds.isEmpty()) {
            return Map.of();
        }
        return doseEventMapper.selectList(new LambdaQueryWrapper<DoseEventPO>()
                        .in(DoseEventPO::getDoseId, doseIds)
                        .orderByAsc(DoseEventPO::getId))
                .stream()
                .collect(Collectors.groupingBy(DoseEventPO::getDoseId));
    }
}
