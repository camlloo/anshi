package dev.anshi.dose;

import dev.anshi.plan.InvalidSpecException;
import dev.anshi.plan.PlanEngine;
import dev.anshi.plan.model.ExpansionResult;
import dev.anshi.plan.model.MealClock;
import dev.anshi.plan.model.MissPolicy;
import dev.anshi.plan.model.PlannedDose;
import dev.anshi.plan.model.ScheduleSpec;
import dev.anshi.dose.model.DoseStatus;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.DoseRecordPO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

/**
 * 把 plan 展开结果物化进 t_dose_record（PLAN-DSL §6 滚动窗口）。
 * 幂等三重保障：
 * 1. 按 (plan_id, version, 展开日) 跳过已展开的天 —— "饭点变更只影响未展开的天"（配置生效边界）；
 * 2. unique(plan_id, planned_at) 唯一索引是并发兜底；
 * 3. 插入撞唯一键捕获后跳过（DuplicateKeyException）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DoseMaterializer {

    private final DoseRecordMapper doseRecordMapper;
    private final TaskRegistrar taskRegistrar;
    private final Clock clock;

    /** @return 新插入的 dose 行数。 */
    public int materialize(DosePlanPO plan, LocalDate from, LocalDate to, MealClock mealClock) {
        ScheduleSpec spec = PlanEngine.parse(plan.getSpec());
        LocalDate anchor = plan.getAnchorDate();
        LocalDate start = from.isBefore(anchor) ? anchor : from;
        if (start.isAfter(to)) {
            return 0;
        }
        Set<LocalDate> expandedDays = findExpandedDays(plan, start, to);

        int inserted = 0;
        for (LocalDate d = start; !d.isAfter(to); d = d.plusDays(1)) {
            // 已展开的天永不重算（I-2：已生成 dose 不动，新展开才用新配置）
            if (expandedDays.contains(d)) {
                continue;
            }
            ExpansionResult result;
            try {
                result = PlanEngine.expand(spec, anchor, d, d, mealClock);
            } catch (InvalidSpecException e) {
                // 入库时已校验过，这里属于脏数据/规则变更，单跳过该天并留日志，不拖垮整批
                log.error("plan {} version {} spec 非法，跳过 {}: {}",
                        plan.getId(), plan.getVersion(), d, e.getErrors());
                continue;
            }
            for (PlannedDose dose : result.doses()) {
                DoseRecordPO row = insert(plan, dose);
                if (row != null) {
                    inserted++;
                    // 新物化的 dose 立即注册延迟任务（提醒/再催/升级/记漏），对账 Job 兜底重挂
                    taskRegistrar.registerFor(row.getId(), dose.plannedAt(),
                            MissPolicy.valueOf(dose.missPolicy().name()));
                }
            }
        }
        return inserted;
    }

    /** 查询窗口内已有 dose 行的"展开日"集合（含跨午夜偏移落在窗口边界的行）。 */
    private Set<LocalDate> findExpandedDays(DosePlanPO plan, LocalDate from, LocalDate to) {
        var rows = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, plan.getId())
                .eq(DoseRecordPO::getPlanVersion, plan.getVersion())
                .ge(DoseRecordPO::getPlannedAt, from.atStartOfDay())
                .lt(DoseRecordPO::getPlannedAt, to.plusDays(1).atStartOfDay())
                .select(DoseRecordPO::getPlannedAt));
        Set<LocalDate> days = new HashSet<>();
        for (DoseRecordPO row : rows) {
            days.add(row.getPlannedAt().toLocalDate());
        }
        return days;
    }

    /** @return 插入成功（含回填 id）的行；撞唯一键返回 null（幂等跳过）。 */
    private DoseRecordPO insert(DosePlanPO plan, PlannedDose dose) {
        DoseRecordPO row = new DoseRecordPO();
        row.setPlanId(plan.getId());
        row.setPlanVersion(plan.getVersion());
        row.setElderId(plan.getElderId());
        row.setPlannedAt(dose.plannedAt());
        row.setDoseText(dose.doseText());
        row.setMissPolicy(dose.missPolicy().name());
        row.setStatus(DoseStatus.PENDING.name());
        row.setEscalationStage(0);
        row.setCreatedAt(LocalDateTime.now(clock));
        try {
            doseRecordMapper.insert(row);
            return row;
        } catch (DuplicateKeyException ignored) {
            // 并发展开或窗口重叠：唯一索引兜底，幂等跳过
            return null;
        }
    }
}
