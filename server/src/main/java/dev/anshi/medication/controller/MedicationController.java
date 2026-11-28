package dev.anshi.medication.controller;

import dev.anshi.common.Result;
import dev.anshi.medication.MedicationService;
import dev.anshi.medication.dto.MedicationDto.CreateReq;
import dev.anshi.medication.dto.MedicationDto.CreateResult;
import dev.anshi.medication.dto.MedicationDto.MedicationView;
import dev.anshi.security.JwtService.AuthPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class MedicationController {

    private final MedicationService medicationService;

    public MedicationController(MedicationService medicationService) {
        this.medicationService = medicationService;
    }

    /** 手动建档 或 确认草稿（draftId + 修订字段）；命中禁忌返回 2103 {warnings}，须 confirmWarnings=true 二次提交。 */
    @PostMapping("/elders/{id}/medications")
    public Result<CreateResult> create(@org.springframework.web.bind.annotation.PathVariable Long id,
                                       @Valid @RequestBody CreateReq req,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.ok(medicationService.create(id, req, principal));
    }

    /** 药单列表（含 ACTIVE/EXPIRED/STOPPED）。 */
    @GetMapping("/medications")
    public Result<List<MedicationView>> list(@RequestParam Long elderId,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.ok(medicationService.list(elderId, principal));
    }
}
