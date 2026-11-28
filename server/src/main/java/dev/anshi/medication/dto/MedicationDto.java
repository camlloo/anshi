package dev.anshi.medication.dto;

import jakarta.validation.constraints.Size;

import java.util.List;

/** 药品建档请求/视图（API.md medication 段）。 */
public final class MedicationDto {

    private MedicationDto() {
    }

    /**
     * 手动建档 或 确认草稿：draftId 为空 = 纯手动；draftId 给出 = 确认草稿（显式字段覆盖草稿）。
     * 命中禁忌规则时须 confirmWarnings=true 二次提交（2103）。
     */
    public record CreateReq(
            String draftId,
            @Size(max = 64) String name,
            @Size(max = 128) String spec,
            @Size(max = 255) String imageUrl,
            boolean confirmWarnings) {
    }

    public record MedicationView(Long id, String name, String spec, String imageUrl,
                                 String source, String status) {
    }

    public record WarningView(String againstDrug, String severity, String advice) {
    }

    public record CreateResult(Long medicationId, List<WarningView> confirmedWarnings) {
    }
}
