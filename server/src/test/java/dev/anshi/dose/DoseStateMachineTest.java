package dev.anshi.dose;

import dev.anshi.dose.model.Actor;
import dev.anshi.dose.model.DoseStatus;
import dev.anshi.dose.model.DoseStateMachine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 状态机矩阵（I-2）：终态不可迁出；MISSED 只能调度器、CANCELLED 只能系统。 */
class DoseStateMachineTest {

    @Test
    void pendingCanTransitByHumanActors() {
        assertTrue(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.TAKEN, Actor.ELDER));
        assertTrue(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.TAKEN, Actor.GUARDIAN));
        assertTrue(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.SKIPPED, Actor.ELDER));
    }

    @Test
    void missedOnlyByScheduler() {
        assertTrue(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.MISSED, Actor.SCHEDULER));
        assertFalse(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.MISSED, Actor.ELDER));
        assertFalse(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.MISSED, Actor.GUARDIAN));
        // 这就是"MISSED/ESCALATED 只能调度器推进，接口返回 403"的收口点
    }

    @Test
    void cancelledOnlyBySystem() {
        assertTrue(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.CANCELLED, Actor.SYSTEM));
        assertFalse(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.CANCELLED, Actor.SCHEDULER));
    }

    @Test
    void terminalStatesAreFrozen() {
        for (DoseStatus terminal : java.util.List.of(DoseStatus.TAKEN, DoseStatus.SKIPPED,
                DoseStatus.MISSED, DoseStatus.CANCELLED)) {
            for (DoseStatus to : DoseStatus.values()) {
                assertFalse(DoseStateMachine.canTransit(terminal, to, Actor.ELDER),
                        terminal + " 是终态，不可迁移到 " + to);
            }
        }
    }

    @Test
    void unknownTransitionsRejected() {
        assertFalse(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.PENDING, Actor.ELDER));
        assertFalse(DoseStateMachine.canTransit(null, DoseStatus.TAKEN, Actor.ELDER));
        assertFalse(DoseStateMachine.canTransit(DoseStatus.PENDING, null, Actor.ELDER));
        assertFalse(DoseStateMachine.canTransit(DoseStatus.PENDING, DoseStatus.TAKEN, null));
    }
}
