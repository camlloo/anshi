package dev.anshi.dose;

import dev.anshi.dose.model.DoseStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 剧本 D（SKIP 策略）："漏了就跳过" —— deadline=30 记漏，不安排再催/升级任务。 */
class DoseSkipPlayTest extends AbstractDosePlayTest {

    @Override
    protected String missPolicy() {
        return "SKIP";
    }

    @Test
    void missAtDeadline30WithoutReremind() {
        advanceMinutes(0);
        assertEquals(1, ticker.runOnce()); // 仅 REMIND@T0
        advanceMinutes(30);
        ticker.runOnce();                  // MISS@T+30（SKIP 无 RE_REMIND/ESCALATE 任务）
        deliveryJob.runOnce();

        assertEquals(java.util.List.of("DOSE_REMIND", "DOSE_MISSED", "DOSE_MISSED"),
                notificationSeq());
        assertEquals(DoseStatus.MISSED.name(), doseRow().getStatus());
        assertEquals(0, doseRow().getEscalationStage(), "SKIP 不经历再催/升级");
        assertEquals(1, events().size());
        assertEquals("MISSED", events().get(0).getToStatus());
    }
}
