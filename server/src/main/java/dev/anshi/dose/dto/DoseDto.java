package dev.anshi.dose.dto;

import dev.anshi.dose.model.SkipReason;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** dose 对外视图与请求体（API.md dose 段）。 */
public final class DoseDto {

    private DoseDto() {
    }

    /** 今日服药卡条目。 */
    public record DoseCardView(Long id, LocalDateTime plannedAt, String doseText, String status,
                               Integer escalationStage, String missPolicy, String missPolicyText,
                               boolean canTake, boolean canSkip) {
    }

    /** take/skip 操作结果：首次操作 idempotent=false，重复点击返回同一终态且 idempotent=true。 */
    public record OperationResult(Long id, String status, boolean idempotent) {
    }

    public record SkipReq(SkipReason reason) {
    }

    public record DoseEventView(Long id, String fromStatus, String toStatus, String actor,
                                Map<String, Object> detail, LocalDateTime createdAt) {
    }

    public record HistoryItem(Long id, LocalDateTime plannedAt, String doseText, String status,
                              Integer escalationStage, String missPolicy, String missPolicyText,
                              List<DoseEventView> events) {
    }

    public record HistoryPage(long total, List<HistoryItem> records) {
    }
}
