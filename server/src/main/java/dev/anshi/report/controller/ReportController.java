package dev.anshi.report.controller;

import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import dev.anshi.common.Result;
import dev.anshi.family.FamilyMembershipService;
import dev.anshi.report.WeeklyReportService;
import dev.anshi.report.WeeklyReportService.WeeklyReport;
import dev.anshi.security.JwtService.AuthPrincipal;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;

/** 周报（API.md report 段）：week 传该周内任意日期（ISO 周一为一周起点），缺省=本周。 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final WeeklyReportService weeklyReportService;
    private final FamilyMembershipService membershipService;
    private final Clock clock;

    public ReportController(WeeklyReportService weeklyReportService,
                            FamilyMembershipService membershipService, Clock clock) {
        this.weeklyReportService = weeklyReportService;
        this.membershipService = membershipService;
        this.clock = clock;
    }

    @GetMapping("/weekly")
    public Result<WeeklyReport> weekly(
            @RequestParam Long elderId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week,
            @AuthenticationPrincipal AuthPrincipal principal) {
        if (principal.isElder()) {
            if (!principal.elderId().equals(elderId)) {
                throw new BizException(ErrorCode.ELDER_TOKEN_CROSS_PROFILE);
            }
        } else {
            membershipService.assertMember(principal.userId(), elderId);
        }
        LocalDate ref = week == null ? LocalDate.now(clock) : week;
        return Result.ok(weeklyReportService.weekly(elderId, ref));
    }
}
