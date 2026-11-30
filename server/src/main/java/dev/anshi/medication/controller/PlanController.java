package dev.anshi.medication.controller;

import dev.anshi.common.Result;
import dev.anshi.family.FamilyMembershipService;
import dev.anshi.medication.PlanAppService;
import dev.anshi.medication.dto.PlanDto.StopReq;
import dev.anshi.security.JwtService.AuthPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 方案生效/停药（API.md medication/plan 段）。 */
@RestController
public class PlanController {

    private final PlanAppService planAppService;
    private final FamilyMembershipService membershipService;

    public PlanController(PlanAppService planAppService, FamilyMembershipService membershipService) {
        this.planAppService = planAppService;
        this.membershipService = membershipService;
    }

    /** 创建给药方案：静态校验(2101) + dry-run(2102) + 立即物化 14 天。 */
    @PostMapping("/api/medications/{id}/plans")
    public Result<Map<String, Object>> create(@PathVariable Long id,
                                              @RequestBody PlanAppService.CreatePlanReq req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.ok(planAppService.createPlan(id, req, principal));
    }

    /** 药品下的方案列表（药箱页展示）。 */
    @org.springframework.web.bind.annotation.GetMapping("/api/medications/{id}/plans")
    public Result<?> list(@PathVariable Long id,
                          @AuthenticationPrincipal AuthPrincipal principal) {
        var med = planAppService.mustFindMedication(id);
        membershipService.assertMember(principal.userId(), med.getElderId());
        return Result.ok(planAppService.listPlans(id));
    }

    /** 变更方案（变更链）：version+1 重生成，旧版本未来 dose CANCELLED 留事件。 */
    @org.springframework.web.bind.annotation.PutMapping("/api/plans/{id}")
    public Result<Map<String, Object>> update(@PathVariable Long id,
                                              @RequestBody PlanAppService.UpdatePlanReq req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.ok(planAppService.updatePlan(id, req, principal));
    }

    /** 停药（含原因，留事件）。 */
    @PostMapping("/api/plans/{id}/stop")
    public Result<Map<String, Object>> stop(@PathVariable Long id, @Valid @RequestBody StopReq req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.ok(planAppService.stop(id, req.reason(), principal));
    }
}
