package dev.anshi.dose;

import dev.anshi.persistence.mapper.DosePlanMapper;
import dev.anshi.persistence.mapper.DoseRecordMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.DoseRecordPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.plan.model.PlanStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * §8 矩阵："同一 plan 并发展开 3 次 → 表行数 = 1 次（唯一索引）"。
 * 不开事务：多线程各自走独立连接（自动提交），唯一索引 uk_dose_plan_planned 是并发兜底。
 * 关闭后台调度：物化注册的任务 score 在真实时钟下已过期，开着 Ticker 会在清理前弹出执行、
 * 把通知以自动提交方式泄漏进库，污染其他上下文的测试断言。
 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
class DoseMaterializerConcurrencyTests {

    @Autowired
    DoseMaterializer materializer;
    @Autowired
    ElderMapper elderMapper;
    @Autowired
    DosePlanMapper dosePlanMapper;
    @Autowired
    DoseRecordMapper doseRecordMapper;
    @Autowired
    dev.anshi.persistence.mapper.NotificationMapper notificationMapper;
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
        elder.setName("并发测试");
        elder.setMealClock("{\"breakfast\":\"07:30\",\"lunch\":\"12:00\",\"dinner\":\"18:30\"}");
        elder.setBedtime(java.time.LocalTime.of(22, 0));
        elder.setCreatedAt(LocalDateTime.now(clock));
        elderMapper.insert(elder);

        plan = new DosePlanPO();
        plan.setMedicationId(1L);
        plan.setElderId(elder.getId());
        plan.setSpec("""
                {"freq":{"type":"DAILY"},
                 "times":[{"slot":"fixed","time":"08:00"}],
                 "course":{"days":30},
                 "missPolicy":"SKIP","doseText":"1 片"}""");
        plan.setAnchorDate(today);
        plan.setVersion(1);
        plan.setStatus(PlanStatus.ACTIVE.name());
        plan.setCreatedAt(LocalDateTime.now(clock));
        dosePlanMapper.insert(plan);
    }

    @AfterEach
    void cleanup() {
        // 并发线程自动提交，事务回滚兜不住，手工清理（含物化动作产生的通知流水）
        doseRecordMapper.delete(new LambdaQueryWrapper<DoseRecordPO>()
                .eq(DoseRecordPO::getPlanId, plan.getId()));
        dosePlanMapper.deleteById(plan.getId());
        elderMapper.deleteById(elder.getId());
        notificationMapper.delete(new LambdaQueryWrapper<dev.anshi.persistence.po.NotificationPO>()
                .eq(dev.anshi.persistence.po.NotificationPO::getElderId, elder.getId()));
    }

    @Test
    void threeConcurrentExpansionsProduceSingleRowSet() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(3);
        CyclicBarrier barrier = new CyclicBarrier(3);
        try {
            List<Callable<Integer>> tasks = List.of(
                    () -> {
                        barrier.await();
                        return materializer.materialize(plan, today, today.plusDays(13),
                                dev.anshi.plan.model.MealClock.defaults());
                    },
                    () -> {
                        barrier.await();
                        return materializer.materialize(plan, today, today.plusDays(13),
                                dev.anshi.plan.model.MealClock.defaults());
                    },
                    () -> {
                        barrier.await();
                        return materializer.materialize(plan, today, today.plusDays(13),
                                dev.anshi.plan.model.MealClock.defaults());
                    });
            int totalInserted = 0;
            for (Future<Integer> f : pool.invokeAll(tasks)) {
                totalInserted += f.get();
            }

            // 每个唯一键恰好插入一次：14 天 × 1 时点 = 14 行
            Long rows = doseRecordMapper.selectCount(new LambdaQueryWrapper<DoseRecordPO>()
                    .eq(DoseRecordPO::getPlanId, plan.getId()));
            assertEquals(14, rows);
            assertEquals(14, totalInserted);
        } finally {
            pool.shutdownNow();
        }
    }
}
