package dev.anshi.dose;

import dev.anshi.dose.model.DoseStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2 验收（时间旅行三剧本）：虚拟时钟拨过一整天，通知与状态序列逐条精确匹配。
 * TAKE_ASAP 剂的时点表：提醒@T0 → 再催@T+30(stage1) → 升级@T+2h(stage2) → 记漏@T+240。
 */
class DoseTimelinePlayTests extends AbstractDosePlayTest {

    /** 剧本 A：全按时 —— 只有一条提醒，其余延迟任务全部 no-op。 */
    @Test
    void playA_allOnTime() {
        advanceMinutes(0);
        assertEquals(1, ticker.runOnce()); // REMIND 到点执行
        assertEquals(java.util.List.of("DOSE_REMIND"), notificationSeq());

        advanceMinutes(5);
        var result = takeByElder();
        assertFalse(result.idempotent());
        assertEquals(DoseStatus.TAKEN.name(), doseRow().getStatus());

        advanceMinutes(30);
        ticker.runOnce();  // RE_REMIND 弹出 → 非 PENDING no-op
        advanceMinutes(90);
        ticker.runOnce();  // ESCALATE 弹出 → no-op
        advanceMinutes(120);
        ticker.runOnce();  // MISS 弹出 → no-op

        assertEquals(1, notifications().size(), "全按时：仅一条提醒，无再催/升级/漏服");
        assertEquals(DoseStatus.TAKEN.name(), doseRow().getStatus());
        assertEquals(1, events().size());
        assertEquals("TAKEN", events().get(0).getToStatus());
        assertEquals(java.util.List.of("dose_taken"), sseSeq());
        deliveryJob.runOnce();
        assertEquals("SENT", notifications().get(0).getStatus());
    }

    /** 剧本 B：30min 未点（再催，stage1），240min 窗口内补服成功。 */
    @Test
    void playB_reRemindThenTakeWithinWindow() {
        advanceMinutes(0);
        ticker.runOnce();
        advanceMinutes(30);
        ticker.runOnce();  // 再催 + stage1
        assertEquals(java.util.List.of("DOSE_REMIND", "DOSE_REMIND_AGAIN"), notificationSeq());
        assertEquals(1, doseRow().getEscalationStage());

        advanceMinutes(30); // T+60，仍在 240min 窗口
        var result = takeByElder();
        assertFalse(result.idempotent());
        assertEquals(DoseStatus.TAKEN.name(), doseRow().getStatus());

        advanceMinutes(60);
        ticker.runOnce();  // 升级 no-op
        advanceMinutes(120);
        ticker.runOnce();  // 记漏 no-op

        assertEquals(2, notifications().size(), "窗口内补服：提醒+再催，无升级无漏服");
        assertEquals(DoseStatus.TAKEN.name(), doseRow().getStatus());
        assertEquals(1, events().size());
        assertEquals("TAKEN", events().get(0).getToStatus());
        assertEquals("ELDER", events().get(0).getActor());
    }

    /** 剧本 C：直接漏 —— 升级链全走完，2 家庭成员收到升级(INAPP+SMS)与漏服通知。 */
    @Test
    void playC_neverTaken_fullEscalationAndMiss() {
        advanceMinutes(0);
        ticker.runOnce();  // 提醒
        advanceMinutes(30);
        ticker.runOnce();  // 再催 stage1
        advanceMinutes(90);
        ticker.runOnce();  // T+2h 升级 stage2
        assertEquals(2, doseRow().getEscalationStage());
        advanceMinutes(120);
        ticker.runOnce();  // T+240 记漏
        deliveryJob.runOnce();

        // 逐条精确匹配（2 家庭成员 × 升级双渠道 + 漏服 INAPP）
        assertEquals(java.util.List.of(
                "DOSE_REMIND",
                "DOSE_REMIND_AGAIN",
                "DOSE_ESCALATED", "DOSE_ESCALATED", "DOSE_ESCALATED", "DOSE_ESCALATED",
                "DOSE_MISSED", "DOSE_MISSED"), notificationSeq());
        assertTrue(notifications().stream().allMatch(n -> "SENT".equals(n.getStatus())),
                "投递后全部 SENT");
        assertEquals(2, notifications().stream().filter(n -> "SMS".equals(n.getChannel())).count());
        assertEquals(DoseStatus.MISSED.name(), doseRow().getStatus());
        assertEquals(1, events().size());
        assertEquals("MISSED", events().get(0).getToStatus());
        assertEquals("SCHEDULER", events().get(0).getActor());
        assertEquals(java.util.List.of("dose_escalated", "dose_missed"), sseSeq());
    }
}
