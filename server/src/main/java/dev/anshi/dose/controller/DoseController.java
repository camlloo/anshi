package dev.anshi.dose.controller;

import dev.anshi.common.Result;
import dev.anshi.dose.DoseService;
import dev.anshi.dose.dto.DoseDto.HistoryPage;
import dev.anshi.dose.dto.DoseDto.OperationResult;
import dev.anshi.dose.dto.DoseDto.SkipReq;
import dev.anshi.security.JwtService.AuthPrincipal;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/doses")
public class DoseController {

    private final DoseService doseService;

    public DoseController(DoseService doseService) {
        this.doseService = doseService;
    }

    /** 今日服药卡（长辈端大字号视图 / 监督者总览共用）。 */
    @GetMapping("/today")
    public Result<?> today(@RequestParam Long elderId, @AuthenticationPrincipal AuthPrincipal principal) {
        doseService.checkElderScope(elderId, principal);
        return Result.ok(doseService.today(elderId));
    }

    /** 历史查询（分页，联审计事件）。 */
    @GetMapping
    public Result<HistoryPage> history(
            @RequestParam Long elderId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @AuthenticationPrincipal AuthPrincipal principal) {
        doseService.checkElderScope(elderId, principal);
        return Result.ok(doseService.history(elderId, from, to, page, size));
    }

    /** 确认服用：CAS 幂等，重复点击返回同一结果且 idempotent=true。 */
    @PostMapping("/{id}/take")
    public Result<OperationResult> take(@PathVariable Long id,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.ok(doseService.take(id, principal));
    }

    /** 主动跳过（原因枚举）→ 通知监督者。 */
    @PostMapping("/{id}/skip")
    public Result<OperationResult> skip(@PathVariable Long id, @Valid @RequestBody SkipReq req,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.ok(doseService.skip(id, req.reason(), principal));
    }
}
