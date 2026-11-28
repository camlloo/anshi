package dev.anshi.dose;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import dev.anshi.family.support.MealClockCodec;
import dev.anshi.plan.PlanEngine;
import dev.anshi.persistence.mapper.DosePlanMapper;
import dev.anshi.persistence.mapper.ElderMapper;
import dev.anshi.persistence.po.DosePlanPO;
import dev.anshi.persistence.po.ElderPO;
import dev.anshi.plan.model.PlanStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 滚动展开任务（PLAN-DSL §6）：每日 00:30 把每个 ACTIVE plan 展开至 today+13（共 14 天窗口）。
 * 注意：@Scheduled 的触发时刻永远跟真实墙钟走；业务上的"今天"一律由注入的 Clock 决定
 * —— 虚拟时钟模式下时间旅行测试直接调 runOnce() 即可，不需要真的等定时器。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RollingExpandJob {

    public static final int HORIZON_DAYS = PlanEngine.HORIZON_DAYS;

    private final DosePlanMapper dosePlanMapper;
    private final ElderMapper elderMapper;
    private final DoseMaterializer materializer;
    private final Clock clock;

    @Scheduled(cron = "0 30 0 * * *", zone = "Asia/Shanghai")
    public void rollDaily() {
        int inserted = runOnce();
        log.info("滚动展开完成：新物化 {} 条 dose", inserted);
    }

    /** 可被测试/管理端直接调用的时间旅行入口。 */
    public int runOnce() {
        LocalDate today = LocalDate.now(clock);
        LocalDate to = today.plusDays(HORIZON_DAYS - 1L);
        List<DosePlanPO> plans = dosePlanMapper.selectList(new LambdaQueryWrapper<DosePlanPO>()
                .eq(DosePlanPO::getStatus, PlanStatus.ACTIVE.name()));
        int total = 0;
        for (DosePlanPO plan : plans) {
            try {
                ElderPO elder = elderMapper.selectById(plan.getElderId());
                if (elder == null) {
                    log.warn("plan {} 的长辈档案 {} 不存在，跳过", plan.getId(), plan.getElderId());
                    continue;
                }
                total += materializer.materialize(plan, today, to,
                        MealClockCodec.from(elder.getMealClock(), elder.getBedtime()));
            } catch (Exception e) {
                // 单个方案失败不拖垮整批（下轮对账/重试兜底）
                log.error("plan {} 滚动展开失败", plan.getId(), e);
            }
        }
        return total;
    }
}
