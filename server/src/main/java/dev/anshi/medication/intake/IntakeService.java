package dev.anshi.medication.intake;

import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.plan.SpecError;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * intake 三道闸（I-1 / 建档链）：
 * 闸1 Provider 调用失败 → 2301（"请手动录入"降级态）；
 * 闸2 schema 校验失败 → 修复回路（错误回喂 Provider，≤2 次）→ 耗尽 2302；
 * 闸3 人工确认 → /elders/{id}/medications 携带 draftId + 修订字段 → 落正式表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntakeService {

    static final int MAX_REPAIRS = 2;

    private final VisionProvider visionProvider;
    private final DraftStore draftStore;

    /** @return draftId（Redis，TTL 24h）。 */
    public String createDraft(byte[] image) {
        String repairHint = null;
        for (int attempt = 0; attempt <= MAX_REPAIRS; attempt++) {
            String raw;
            try {
                raw = visionProvider.recognize(image, repairHint);
            } catch (Exception e) {
                // 闸1：Provider 不可用 → 降级手动录入
                log.warn("视觉解析 Provider 失败: {}", e.getMessage());
                throw new BizException(ErrorCode.INTAKE_PARSE_FAILED);
            }
            MedicationDraft draft;
            List<SpecError> errors;
            try {
                draft = DraftParser.parse(raw);
                errors = DraftParser.validate(draft);
            } catch (IllegalArgumentException e) {
                // 结构非法：进入修复回路
                errors = List.of(new SpecError("spec", e.getMessage()));
                draft = null;
            }
            if (draft != null && errors.isEmpty()) {
                return draftStore.save(draft);
            }
            // 闸2：schema 不过 → 修复回路（错误回喂），耗尽 → 2302
            repairHint = "字段必须符合：name(必填,≤64字)、spec(≤128)、doseText(必填,≤128)、usage(≤255)。"
                    + "当前错误：" + errors.stream()
                    .map(e -> e.field() + ": " + e.message())
                    .collect(Collectors.joining("；"));
            log.info("草稿 schema 校验未通过（第 {} 次尝试），进入修复回路: {}", attempt + 1, errors);
        }
        throw new BizException(ErrorCode.INTAKE_SCHEMA_INVALID);
    }

    public MedicationDraft loadDraft(String draftId) {
        MedicationDraft draft = draftStore.load(draftId);
        if (draft == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "草稿不存在或已过期（24h），请重新拍照");
        }
        return draft;
    }

    public void discardDraft(String draftId) {
        draftStore.delete(draftId);
    }
}
