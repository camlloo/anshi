package dev.anshi.medication.intake;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.anshi.plan.SpecError;

import java.util.ArrayList;
import java.util.List;

/**
 * 草稿解析 + schema 校验（I-1 第二道闸）。
 * 与给药 spec 相反，草稿对未知字段宽松（LLM 可能附加说明性字段，忽略即可）；
 * 字段级错误列表回喂 Provider 修复（≤2 次），耗尽转 2302。
 */
public final class DraftParser {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private DraftParser() {
    }

    /** 解析 LLM 原始输出（容忍 ```json 围栏）；结构非法抛 IllegalArgumentException。 */
    public static MedicationDraft parse(String raw) {
        String json = stripFences(raw);
        try {
            return MAPPER.readValue(json, MedicationDraft.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON 解析失败: " + e.getMessage());
        }
    }

    public static List<SpecError> validate(MedicationDraft draft) {
        List<SpecError> errors = new ArrayList<>();
        if (draft.name() == null || draft.name().isBlank()) {
            errors.add(new SpecError("name", "药品名必填"));
        } else if (draft.name().length() > 64) {
            errors.add(new SpecError("name", "药品名 ≤ 64 字"));
        }
        if (draft.spec() != null && draft.spec().length() > 128) {
            errors.add(new SpecError("spec", "规格 ≤ 128 字"));
        }
        if (draft.doseText() == null || draft.doseText().isBlank()) {
            errors.add(new SpecError("doseText", "单次剂量文本必填"));
        } else if (draft.doseText().length() > 128) {
            errors.add(new SpecError("doseText", "剂量文本 ≤ 128 字"));
        }
        if (draft.usage() != null && draft.usage().length() > 255) {
            errors.add(new SpecError("usage", "用法 ≤ 255 字"));
        }
        return errors;
    }

    /** 剥掉 ```json ... ``` 围栏与前后空白。 */
    static String stripFences(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("```")) {
            int firstLineEnd = s.indexOf('\n');
            s = firstLineEnd >= 0 ? s.substring(firstLineEnd + 1) : s.substring(3);
            int fenceEnd = s.lastIndexOf("```");
            if (fenceEnd >= 0) {
                s = s.substring(0, fenceEnd);
            }
        }
        // 截取首个 { 到最后一个 }（LLM 偶尔在 JSON 外带说明文字）
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            s = s.substring(start, end + 1);
        }
        return s.trim();
    }
}
