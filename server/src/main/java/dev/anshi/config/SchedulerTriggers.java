package dev.anshi.config;

import dev.anshi.dose.DelayQueueTicker;
import dev.anshi.dose.ReconcileJob;
import dev.anshi.notify.NotifyDeliveryJob;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 后台调度触发器（独立装配，可用 anshi.scheduler.enabled=false 整体关闭）。
 * 独立出来的原因：虚拟时钟时间旅行测试需要完全手动驱动 runOnce()，
 * 若真实墙钟的 @Scheduled 在断言间隙触发，会在测试事务之外的连接里执行动作，破坏确定性。
 * 运行/演示模式（含 virtual+DevClockController）默认开启。
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "anshi.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulerTriggers {

    private final DelayQueueTicker ticker;
    private final NotifyDeliveryJob deliveryJob;
    private final ReconcileJob reconcileJob;

    public SchedulerTriggers(DelayQueueTicker ticker, NotifyDeliveryJob deliveryJob, ReconcileJob reconcileJob) {
        this.ticker = ticker;
        this.deliveryJob = deliveryJob;
        this.reconcileJob = reconcileJob;
    }

    /** 快通道：每秒弹出到期延迟任务。 */
    @Scheduled(fixedDelay = 1000)
    public void tickDelayQueue() {
        ticker.runOnce();
    }

    /** 通知投递：每 30 秒。 */
    @Scheduled(fixedDelay = 30_000)
    public void deliverNotifications() {
        deliveryJob.runOnce();
    }

    /** 慢通道对账：每 5 分钟。 */
    @Scheduled(cron = "0 */5 * * * *", zone = "Asia/Shanghai")
    public void reconcile() {
        reconcileJob.runOnce();
    }
}
