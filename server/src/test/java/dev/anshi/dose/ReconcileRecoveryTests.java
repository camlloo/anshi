package dev.anshi.dose;

import dev.anshi.dose.model.DoseStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * kill -9 重启恢复（I-3 不丢不重）：清空 ZSET 模拟进程死亡后 Redis 延迟队列丢失，
 * 仅靠慢通道对账 Job 应恢复出与正常剧本 C 完全一致的最终序列。
 */
class ReconcileRecoveryTests extends AbstractDosePlayTest {

    @Test
    void lostQueueRecoveredBySweep_sameSequenceAsNormalPlay() {
        // 1) 进程死在 T0+2 分钟：延迟队列全丢（模拟 kill -9 后 Redis 无持久化的最坏情况）
        advanceMinutes(2);
        redis.delete(TaskRegistrar.KEY);

        // 2) 重启后：对账 Job 跑起来（此刻 08:02：已过提醒点、未过再催/死线）
        reconcile().runOnce();
        // 提醒被慢通道补上（dedup 保证只一条）；未来任务重新挂回队列
        assertEquals(java.util.List.of("DOSE_REMIND"), notificationSeq());

        // 3) 时间继续走，快通道恢复正常接管
        advanceMinutes(28);      // 08:30
        ticker.runOnce();        // 重挂的 RE_REMIND 到点
        advanceMinutes(90);      // 10:00
        ticker.runOnce();        // 重挂的 ESCALATE
        advanceMinutes(120);     // 12:00
        ticker.runOnce();        // 重挂的 MISS
        deliveryJob.runOnce();

        // 4) 最终序列与正常剧本 C 逐条一致 —— 不丢
        assertEquals(java.util.List.of(
                "DOSE_REMIND",
                "DOSE_REMIND_AGAIN",
                "DOSE_ESCALATED", "DOSE_ESCALATED", "DOSE_ESCALATED", "DOSE_ESCALATED",
                "DOSE_MISSED", "DOSE_MISSED"), notificationSeq());
        assertEquals(DoseStatus.MISSED.name(), doseRow().getStatus());
        assertEquals(1, events().size());

        // 5) 对账反复跑也不产生第二条 —— 不重（dedup + CAS）
        reconcile().runOnce();
        reconcile().runOnce();
        assertEquals(8, notifications().size());
        assertEquals(DoseStatus.MISSED.name(), doseRow().getStatus());
    }

    @Test
    void overduePastDeadlineFlippedDirectlyBySweep() {
        // 直接跳过快通道：时间从 T0 拨到死线之后（TAKE_ASAP：+240min）
        advanceMinutes(241);
        redis.delete(TaskRegistrar.KEY);

        reconcile().runOnce(); // 慢通道直接 CAS 记漏 + 通知
        assertEquals(DoseStatus.MISSED.name(), doseRow().getStatus());
        assertEquals(java.util.List.of("DOSE_MISSED", "DOSE_MISSED"), notificationSeq(),
                "跳过提醒链直达死线：只有漏服通知");
        assertEquals(1, events().size());

        // 快通道随后运行：无任务可执行、无重复通知
        assertEquals(0, ticker.runOnce());
        reconcile().runOnce();
        assertEquals(2, notifications().size());
    }

    private ReconcileJob reconcile() {
        return reconcileJob;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ReconcileJob reconcileJob;
}
