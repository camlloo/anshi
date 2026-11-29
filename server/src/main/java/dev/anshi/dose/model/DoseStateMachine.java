package dev.anshi.dose.model;

import java.util.EnumSet;
import java.util.Set;

/**
 * dose 状态机（I-2：状态只走状态机）。纯域、可穷举单测。
 * 合法迁移：
 *   PENDING → TAKEN   (ELDER / GUARDIAN)
 *   PENDING → SKIPPED (ELDER / GUARDIAN)
 *   PENDING → MISSED  (SCHEDULER only —— 对外接口永远给不出这个迁移，403 收口)
 *   PENDING → CANCELLED (SYSTEM only —— 方案停药/变更链)
 *   CANCELLED → PENDING (SYSTEM only —— 变更链版本重生成：旧版本已取消的"未来药"
 *                        由新版本重新生效；人工视角 CANCELLED 仍是终态，此例外仅限引擎)
 *   TAKEN / SKIPPED / MISSED 是绝对终态，任何角色不可迁出。
 */
public final class DoseStateMachine {

    private static final Set<DoseStatus> TERMINAL =
            EnumSet.of(DoseStatus.TAKEN, DoseStatus.SKIPPED, DoseStatus.MISSED);

    private DoseStateMachine() {
    }

    public static boolean canTransit(DoseStatus from, DoseStatus to, Actor actor) {
        if (from == null || to == null || actor == null) {
            return false;
        }
        if (TERMINAL.contains(from)) {
            return false;
        }
        if (from == DoseStatus.PENDING) {
            return switch (to) {
                case TAKEN, SKIPPED -> actor == Actor.ELDER || actor == Actor.GUARDIAN;
                case MISSED -> actor == Actor.SCHEDULER;
                case CANCELLED -> actor == Actor.SYSTEM;
                default -> false;
            };
        }
        if (from == DoseStatus.CANCELLED) {
            return to == DoseStatus.PENDING && actor == Actor.SYSTEM;
        }
        return false;
    }
}
