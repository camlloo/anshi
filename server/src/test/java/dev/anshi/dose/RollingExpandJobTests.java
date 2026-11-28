package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.persistence.mapper.DosePlanMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.plan.model.PlanStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 滚动任务：只展开 ACTIVE 方案；窗口 today..today+13；同日重跑幂等。 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@Transactional
class RollingExpandJobTests {

    @Autowired
    RollingExpandJob job;
    @Autowired
    ElderMapper elderMapper;
    @Autowired
    DosePlanMapper dosePlanMapper;
    @Autowired
    DoseRecordMapper doseRecordMapper;
    @Autowired
    Clock clock;

    private ElderPO elder;
    private DosePlanPO activePlan;
    private DosePlanPO expiredPlan;
    private LocalDate today;

    @BeforeEach
    void seed() {
        today = LocalDate.now(clock);
        elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("滚动任务测试");
        elder.setMealClock("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}");
        elder.setBedtime(LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now(clock));
        elderMapper.insert(elder);

        String spec = """
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "course":{"days":30},
                 "missPolicy":"SKIP","doseText":"1 片"}""";

        activePlan = planOf(spec, PlanStatus.ACTIVE);
        dosePlanMapper.insert(activePlan);
        expiredPlan = planOf(spec, PlanStatus.EXPIRED);
        dosePlanMapper.insert(expiredPlan);
    }

    private DosePlanPO planOf(String spec, PlanStatus status) {
        DosePlanPO plan = new DosePlanPO();
        plan.setMedicationId(1L);
        plan.setElderId(elder.getId());
        plan.setSpec(spec);
        plan.setAnchorDate(today);
        plan.setVersion(1);
        plan.setStatus(status.name());
        plan.setCreatedAt(LocalDateTime.now(clock));
        return plan;
    }

    private long countByPlan(Long planId) {
        return doseRecordMapper.selectCount(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, planId));
    }

    @Test
    void runOnceExpandsOnlyActivePlansWithinHorizon() {
        int inserted = job.runOnce();
        assertEquals(14, inserted);
        assertEquals(14, countByPlan(activePlan.getId()));
        assertEquals(0, countByPlan(expiredPlan.getId()));

        var rows = doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, activePlan.getId())
                .orderByAsc(DoseRecordPO::getPlannedAt));
        assertEquals(today.atTime(8, 0), rows.get(0).getPlannedAt());
        assertTrue(rows.get(rows.size() - 1).getPlannedAt().toLocalDate()
                .isBefore(today.plusDays(14)), "窗口止于 today+13");
    }

    @Test
    void runOnceIsIdempotentSameDay() {
        job.runOnce();
        int second = job.runOnce();
        assertEquals(0, second);
        assertEquals(14, countByPlan(activePlan.getId()));
    }
}
