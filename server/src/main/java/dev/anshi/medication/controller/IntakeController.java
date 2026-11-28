package dev.anshi.medication.controller;

import dev.anshi.common.Result;
import dev.anshi.medication.intake.IntakeService;
import dev.anshi.medication.intake.MedicationDraft;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * 拍照建档草稿（API.md intake）：multipart 图片 → VisionProvider → 草稿只进 Redis（TTL 24h）。
 * 失败返回 2301/2302（前端降级"请手动录入"）。
 */
@RestController
public class IntakeController {

    private final IntakeService intakeService;

    public IntakeController(IntakeService intakeService) {
        this.intakeService = intakeService;
    }

    @PostMapping(value = "/api/intake/draft", consumes = "multipart/form-data")
    public Result<Map<String, Object>> draft(@RequestParam("image") MultipartFile image) throws IOException {
        if (image == null || image.isEmpty()) {
            throw new dev.anshi.common.BizException(dev.anshi.common.ErrorCode.PARAM_INVALID, "图片不能为空");
        }
        String draftId = intakeService.createDraft(image.getBytes());
        MedicationDraft draft = intakeService.loadDraft(draftId);
        return Result.ok(Map.of(
                "draftId", draftId,
                "draft", Map.of(
                        "name", draft.name() == null ? "" : draft.name(),
                        "spec", draft.spec() == null ? "" : draft.spec(),
                        "doseText", draft.doseText() == null ? "" : draft.doseText(),
                        "usage", draft.usage() == null ? "" : draft.usage())));
    }
}
