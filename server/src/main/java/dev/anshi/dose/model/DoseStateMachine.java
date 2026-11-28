package dev.anshi.dose.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * dose 状态机（I-2：状态只走状态机）。纯域、可穷举单测。
 * 合法迁移（from=PENDING 才可迁出，四个终态不可再动）：
 *   PENDING → TAKEN   (ELDER / GUARDIAN)
 *   PENDING → SKIPPED (ELDER / GUARDIAN)
 *   PENDING → MISSED  (SCHEDULER only —— 对外接口永远给不出这个迁移，403 收口)
 *   PENDING → CANCELLED (SYSTEM only —— 方案变更链)
 */
public final class DoseStateMachine {

    private static final Set<DoseStatus> TERMINAL =
            EnumSet.of(DoseStatus.TAKEN, DoseStatus.SKIPPED, DoseStatus.MISSED, DoseStatus.CANCELLED);

    private DoseStateMachine() {
    }

    public static boolean canTransit(DoseStatus from, DoseStatus to, Actor actor) {
        if (from == null || to == null || actor == null) {
            return false;
        }
        if (TERMINAL.contains(from) || from != DoseStatus.PENDING) {
            return false;
        }
        return switch (to) {
            case TAKEN, SKIPPED -> actor == Actor.ELDER || actor == Actor.GUARDIAN;
            case MISSED -> actor == Actor.SCHEDULER;
            case CANCELLED -> actor == Actor.SYSTEM;
            default -> false;
        };
    }
}
