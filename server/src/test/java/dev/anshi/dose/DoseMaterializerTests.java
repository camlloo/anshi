package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.family.support.MealClockCodec;
import dev.anshi.persistence.mapper.DosePlanMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.plan.model.MealClock;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 物化链路集成测：真实 MySQL。类级事务回滚，不污染库。
 * 核心语义：同一窗口重算幂等；饭点变更只影响未展开的天（已物化行永不动，I-2）。
 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
@Transactional
class DoseMaterializerTests {

    private static final String MEAL_CLOCK_A = "{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}";
    private static final String MEAL_CLOCK_B = "{\"breakfast\":\"08:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}";

    @Autowired
    DoseMaterializer materializer;
    @Autowired
    ElderMapper elderMapper;
    @Autowired
    DosePlanMapper dosePlanMapper;
    @Autowired
    DoseRecordMapper doseRecordMapper;
    @Autowired
    Clock clock;

    private ElderPO elder;
    private DosePlanPO plan;
    private LocalDate today;

    @BeforeEach
    void seed() {
        today = LocalDate.now(clock);
        elder = new ElderPO();
        elder.setOwnerUserId(1L);
        elder.setName("测试奶奶");
        elder.setMealClock(MEAL_CLOCK_A);
        elder.setBedtime(LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now(clock));
        elderMapper.insert(elder);

        plan = new DosePlanPO();
        plan.setMedicationId(1L);
        plan.setElderId(elder.getId());
        plan.setSpec("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"after_breakfast","offset_min":30}],
                 "course":{"days":60},
                 "missPolicy":"TAKE_ASAP","doseText":"1 片"}""");
        plan.setAnchorDate(today);
        plan.setVersion(1);
        plan.setStatus(PlanStatus.ACTIVE.name());
        plan.setCreatedAt(LocalDateTime.now(clock));
        dosePlanMapper.insert(plan);
    }

    private int countRows() {
        return doseRecordMapper.selectCount(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, plan.getId())).intValue();
    }

    private List<DoseRecordPO> rows() {
        return doseRecordMapper.selectList(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, plan.getId())
                .orderByAsc(DoseRecordPO::getPlannedAt));
    }

    @Test
    void materializeIsIdempotentAcrossReruns() {
        MealClock meals = MealClockCodec.from(elder.getMealClock(), elder.getBedtime());
        int first = materializer.materialize(plan, today, today.plusDays(13), meals);
        assertEquals(14, first); // 14 天 × 每天 1 次
        assertEquals(14, countRows());
        assertEquals(today.atTime(8, 0), rows().get(0).getPlannedAt()); // 07:30 + 30min

        // 重跑同一窗口：0 新增，行数不变（幂等）
        int second = materializer.materialize(plan, today, today.plusDays(13), meals);
        assertEquals(0, second);
        assertEquals(14, countRows());
    }

    @Test
    void mealClockChangeKeepsExpandedDaysUntouched() {
        // 第一天：按 07:30 展开全部 14 天
        materializer.materialize(plan, today, today.plusDays(13),
                MealClockCodec.from(MEAL_CLOCK_A, elder.getBedtime()));

        // 长辈把早饭改到 08:30
        elder.setMealClock(MEAL_CLOCK_B);
        elderMapper.updateById(elder);

        // 同窗口重跑：已展开的天全部跳过，绝不出 09:00 的新行
        int inserted = materializer.materialize(plan, today, today.plusDays(13),
                MealClockCodec.from(MEAL_CLOCK_B, elder.getBedtime()));
        assertEquals(0, inserted);
        assertEquals(14, countRows());
        // 已物化行仍是 08:00 —— 饭点变更绝不改动已生成的 dose
        rows().forEach(row -> assertEquals(LocalTime.of(8, 0), row.getPlannedAt().toLocalTime()));
    }

    @Test
    void mealClockChangeAppliesToNotYetExpandedDays() {
        // 今天起已展开 3 天（今天..今天+2）
        materializer.materialize(plan, today, today.plusDays(2),
                MealClockCodec.from(MEAL_CLOCK_A, elder.getBedtime()));
        assertEquals(3, countRows());

        // 改饭点后滚动到明天：昨天已展开的天保留，新天按新饭点展开
        elder.setMealClock(MEAL_CLOCK_B);
        elderMapper.updateById(elder);
        LocalDate tomorrow = today.plusDays(1);
        int inserted = materializer.materialize(plan, tomorrow, tomorrow.plusDays(13),
                MealClockCodec.from(MEAL_CLOCK_B, elder.getBedtime()));
        // 窗口明天..明天+13：今天+1/+2 已展开跳过；今天+3..明天+13 共 12 天按 09:00 展开
        assertEquals(12, inserted);
        assertEquals(15, countRows());
        assertTrue(rows().stream().anyMatch(row ->
                        row.getPlannedAt().equals(tomorrow.plusDays(2).atTime(9, 0))),
                "新展开的天应使用改后的饭点 09:00");
    }

    @Test
    void futureAnchorClampsWindowStart() {
        plan.setAnchorDate(today.plusDays(2));
        dosePlanMapper.updateById(plan);
        int inserted = materializer.materialize(plan, today, today.plusDays(13),
                MealClockCodec.from(elder.getMealClock(), elder.getBedtime()));
        assertEquals(12, inserted); // 锚定日..今天+13
    }
}
