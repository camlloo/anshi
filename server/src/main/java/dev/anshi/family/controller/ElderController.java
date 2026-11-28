package dev.anshi.family.controller;

import dev.anshi.common.Result;
import dev.anshi.family.ElderService;
import dev.anshi.family.FamilyMembershipService;
import dev.anshi.family.dto.ElderDto.CreateReq;
import dev.anshi.family.dto.ElderDto.ElderView;
import dev.anshi.family.dto.ElderDto.InviteReq;
import dev.anshi.family.dto.ElderDto.UpdateReq;
import dev.anshi.security.JwtService.AuthPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 长辈档案（API.md family 段）。 */
@RestController
@RequestMapping("/api/elders")
public class ElderController {

    private final ElderService elderService;
    private final FamilyMembershipService membershipService;

    public ElderController(ElderService elderService, FamilyMembershipService membershipService) {
        this.elderService = elderService;
        this.membershipService = membershipService;
    }

    @PostMapping
    public Result<Map<String, Long>> create(@Valid @RequestBody CreateReq req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        requireUser(principal);
        Long elderId = elderService.create(principal.userId(), req.name(), req.birthday(),
                req.mealClock(), req.bedtime());
        return Result.ok(Map.of("elderId", elderId));
    }

    @GetMapping
    public Result<List<ElderView>> listMine(@AuthenticationPrincipal AuthPrincipal principal) {
        requireUser(principal);
        return Result.ok(elderService.listMine(principal.userId()));
    }

    @GetMapping("/{id}")
    public Result<ElderView> get(@PathVariable Long id,
                                 @AuthenticationPrincipal AuthPrincipal principal) {
        requireUser(principal);
        membershipService.assertMember(principal.userId(), id);
        return Result.ok(elderService.get(id, elderService.roleOf(principal.userId(), id)));
    }

    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody UpdateReq req,
                               @AuthenticationPrincipal AuthPrincipal principal) {
        requireUser(principal);
        membershipService.assertMember(principal.userId(), id);
        elderService.update(id, req.name(), req.birthday(), req.mealClock(), req.bedtime());
        return Result.ok();
    }

    /** 邀请其他监护人（按手机号）。 */
    @PostMapping("/{id}/members")
    public Result<Map<String, Long>> invite(@PathVariable Long id, @Valid @RequestBody InviteReq req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        requireUser(principal);
        membershipService.assertMember(principal.userId(), id);
        Long invitedUserId = elderService.inviteGuardian(id, req.phone());
        return Result.ok(Map.of("userId", invitedUserId));
    }

    private static void requireUser(AuthPrincipal principal) {
        if (principal.isElder()) {
            throw new dev.anshi.common.BizException(dev.anshi.common.ErrorCode.FORBIDDEN,
                    "长辈端令牌无权执行档案操作");
        }
    }
}
