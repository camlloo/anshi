package dev.anshi.medication;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.dose.DoseMaterializer;
import dev.anshi.dose.DoseTaskExecutor;
import dev.anshi.dose.model.Actor;
import dev.anshi.dose.model.DoseStatus;
import dev.anshi.dose.model.DoseStateMachine;
import dev.anshi.family.FamilyMembershipService;
import dev.anshi.family.support.MealClockCodec;
import dev.anshi.persistence.mapper.DosePlanMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.mapper.MedicationMapper;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.persistence.po.MedicationPO;
import dev.anshi.medication.model.MedicationStatus;
import dev.anshi.plan.DryRunEmptyException;
import dev.anshi.plan.InvalidSpecException;
import dev.anshi.plan.PlanEngine;
import dev.anshi.plan.model.PlanStatus;
import dev.anshi.plan.model.ScheduleSpec;
import dev.anshi.security.JwtService.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 方案生效链（建档链最后一环，M1 引擎的应用层）：
 * 创建 = parse → 静态校验(2101) → dry-run(2102) → 落 t_dose_plan → 立即物化未来 14 天；
 * 停药 = 方案 CANCELLED + 药 STOPPED + 未来 PENDING dose 批量 CANCELLED 留事件。
 * （变更链 PUT /plans/{id} 的 version 重生成为独立增量，后续里程碑补。）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanAppService {

    private final MedicationService medicationService;
    private final MedicationMapper medicationMapper;
    private final ElderMapper elderMapper;
    private final DosePlanMapper dosePlanMapper;
    private final DoseRecordMapper doseRecordMapper;
    private final DoseMaterializer materializer;
    private final DoseTaskExecutor taskExecutor;
    private final FamilyMembershipService membershipService;
    private final Clock clock;

    public MedicationPO mustFindMedication(Long medicationId) {
        return medicationService.mustFind(medicationId);
    }

    /** 药品下的方案列表（药箱页展示，新版本在前）。 */
    public List<Map<String, Object>> listPlans(Long medicationId) {
        return dosePlanMapper.selectList(new LambdaQueryWrapper<DosePlanPO>()
                        .eq(DosePlanPO::getMedicationId, medicationId)
                        .orderByDesc(DosePlanPO::getVersion))
                .stream().map(p -> {
                    Map<String, Object> view = new LinkedHashMap<>();
                    view.put("id", p.getId());
                    view.put("version", p.getVersion());
                    view.put("status", p.getStatus());
                    view.put("anchorDate", p.getAnchorDate());
                    view.put("endDate", p.getEndDate());
                    view.put("spec", PlanEngine.parse(p.getSpec()));
                    return view;
                }).toList();
    }

    public record CreatePlanReq(String spec, LocalDate anchorDate) {
    }

    public record UpdatePlanReq(String spec, String reason) {
    }

    /** 创建方案：2101 静态校验 → 2102 dry-run → 落库 v1 → 立即物化未来 14 天。 */
    @Transactional
    public Map<String, Object> createPlan(Long medicationId, CreatePlanReq req, AuthPrincipal principal) {
        MedicationPO med = medicationService.mustFind(medicationId);
        assertWritable(med.getElderId(), principal);

        ScheduleSpec spec = PlanEngine.parse(req.spec());
        LocalDate anchor = req.anchorDate() == null ? LocalDate.now(clock) : req.anchorDate();
        List<dev.anshi.plan.SpecError> errors = PlanEngine.validate(spec, anchor);
        if (!errors.isEmpty()) {
            throw new InvalidSpecException(errors);
        }
        ElderPO elder = elderMapper.selectById(med.getElderId());
        PlanEngine.dryRun(spec, anchor, MealClockCodec.from(elder.getMealClock(), elder.getBedtime()));

        DosePlanPO plan = new DosePlanPO();
        plan.setMedicationId(medicationId);
        plan.setElderId(med.getElderId());
        plan.setSpec(PlanEngine.toJson(spec));
        plan.setAnchorDate(anchor);
        plan.setEndDate(courseEnd(spec, anchor));
        plan.setVersion(1);
        plan.setStatus(PlanStatus.ACTIVE.name());
        plan.setCreatedAt(LocalDateTime.now(clock));
        dosePlanMapper.insert(plan);

        int expanded = materializer.materialize(plan, LocalDate.now(clock),
                LocalDate.now(clock).plusDays(PlanEngine.HORIZON_DAYS - 1L),
                MealClockCodec.from(elder.getMealClock(), elder.getBedtime()));
        log.info("方案 {} v{} 生效：物化 {} 条 dose", plan.getId(), plan.getVersion(), expanded);
        return Map.of("planId", plan.getId(), "version", plan.getVersion(), "expandedDoses", expanded);
    }

    /**
     * 变更链（PLAN-DSL §6）：编辑方案 → version+1 新 spec（anchor 永不隐式重锚）→
     * 旧版本未来 PENDING dose 批量 CANCELLED 留事件 → 新版本从今天起重生成
     * （撞唯一键时由物化器重开旧版本已取消的未来药，见 DoseMaterializer.reopenIfSuperseded）。
     */
    @Transactional
    public Map<String, Object> updatePlan(Long planId, UpdatePlanReq req, AuthPrincipal principal) {
        DosePlanPO plan = dosePlanMapper.selectById(planId);
        if (plan == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        assertWritable(plan.getElderId(), principal);
        if (!PlanStatus.ACTIVE.name().equals(plan.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "方案已停用，不可修改");
        }

        // 新 spec 先完整走一遍校验/dry-run，不合法则一切保持原样
        ScheduleSpec newSpec = PlanEngine.parse(req.spec());
        List<dev.anshi.plan.SpecError> errors = PlanEngine.validate(newSpec, plan.getAnchorDate());
        if (!errors.isEmpty()) {
            throw new InvalidSpecException(errors);
        }
        ElderPO elder = elderMapper.selectById(plan.getElderId());
        PlanEngine.dryRun(newSpec, plan.getAnchorDate(),
                MealClockCodec.from(elder.getMealClock(), elder.getBedtime()));

        int oldVersion = plan.getVersion();

        // 1) 旧版本未来 PENDING dose 批量 CANCELLED 留事件（历史 dose 永不改动）
        int cancelled = cancelFuturePending(planId, req.reason() == null ? "方案变更" : req.reason());

        // 2) 方案升版
        plan.setVersion(oldVersion + 1);
        plan.setSpec(PlanEngine.toJson(newSpec));
        plan.setEndDate(courseEnd(newSpec, plan.getAnchorDate()));
        dosePlanMapper.updateById(plan);

        // 3) 新版本从今天起重生成未来 14 天（重开机制接管同 plannedAt 的旧取消行）
        int expanded = materializer.materialize(plan, LocalDate.now(clock),
                LocalDate.now(clock).plusDays(PlanEngine.HORIZON_DAYS - 1L),
                MealClockCodec.from(elder.getMealClock(), elder.getBedtime()));
        log.info("方案 {} 变更 v{} → v{}：取消 {} 条，重生成 {} 条", planId, oldVersion, plan.getVersion(),
                cancelled, expanded);
        return Map.of("planId", planId, "version", plan.getVersion(),
                "cancelledDoses", cancelled, "expandedDoses", expanded);
    }

    /** 取消方案未来全部 PENDING dose（停药与变更链共用），留事件。 */
    private int cancelFuturePending(Long planId, String reason) {
        List<DoseRecordPO> futurePending = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId)
                .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                .ge(DoseRecordPO::getPlannedAt, LocalDateTime.now(clock)));
        int cancelled = 0;
        for (DoseRecordPO dose : futurePending) {
            if (!DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.CANCELLED, Actor.SYSTEM)) {
                throw new IllegalStateException("状态机拒绝 CANCELLED 迁移");
            }
            int updated = doseRecordMapper.update(null, new LambdaUpdateWrapper<DoseRecordPO>()
                    .eq(DoseRecordPO::getId, dose.getId())
                    .eq(DoseRecordPO::getStatus, DoseStatus.PENDING.name())
                    .set(DoseRecordPO::getStatus, DoseStatus.CANCELLED.name()));
            if (updated > 0) {
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("reason", reason);
                detail.put("planStopped", true);
                taskExecutor.recordEvent(dose, DoseStatus.PENDING, DoseStatus.CANCELLED, Actor.SYSTEM, detail);
                cancelled++;
            }
        }
        return cancelled;
    }

    @Transactional
    public Map<String, Object> stop(Long planId, String reason, AuthPrincipal principal) {
        DosePlanPO plan = dosePlanMapper.selectById(planId);
        if (plan == null) {
            throw new BizException(ErrorCode.NOT_FOUND);
        }
        assertWritable(plan.getElderId(), principal);
        if (!PlanStatus.ACTIVE.name().equals(plan.getStatus())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "方案已停用");
        }
        plan.setStatus(PlanStatus.CANCELLED.name());
        dosePlanMapper.updateById(plan);

        // 药单状态：停药 → STOPPED
        MedicationPO med = medicationMapper.selectById(plan.getMedicationId());
        if (med != null) {
            med.setStatus(MedicationStatus.STOPPED.name());
            medicationMapper.updateById(med);
        }

        int cancelled = cancelFuturePending(planId, reason);
        return Map.of("planId", planId, "cancelledDoses", cancelled);
    }

    private void assertWritable(Long elderId, AuthPrincipal principal) {
        if (principal.isElder()) {
            throw new BizException(ErrorCode.FORBIDDEN, "长辈端令牌无权修改给药方案");
        }
        membershipService.assertMember(principal.userId(), elderId);
    }

    private static LocalDate courseEnd(ScheduleSpec spec, LocalDate anchor) {
        LocalDate end = null;
        if (spec.course() != null) {
            if (spec.course().until() != null) {
                end = spec.course().until();
            }
            if (spec.course().days() != null) {
                LocalDate byDays = anchor.plusDays(spec.course().days() - 1L);
                end = end == null ? byDays : (end.isBefore(byDays) ? end : byDays);
            }
        }
        return end;
    }
}
