package dev.anshi.family.controller;

import dev.anshi.common.Result;
import dev.anshi.family.PairCodeService;
import dev.anshi.family.dto.LoginReq;
import dev.anshi.family.dto.LoginResp;
import dev.anshi.family.dto.RegisterReq;
import dev.anshi.family.service.AuthService;
import dev.anshi.security.JwtService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "auth", description = "监督者账号：注册/登录（长辈端走 /auth/elder-code 换短令牌）")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final PairCodeService pairCodeService;
    private final JwtService jwtService;

    public AuthController(AuthService authService, PairCodeService pairCodeService, JwtService jwtService) {
        this.authService = authService;
        this.pairCodeService = pairCodeService;
        this.jwtService = jwtService;
    }

    @Operation(summary = "注册监督者账号")
    @PostMapping("/register")
    public Result<Map<String, Long>> register(@Valid @RequestBody RegisterReq req) {
        return Result.ok(Map.of("userId", authService.register(req.username(), req.password())));
    }

    @Operation(summary = "登录，返回监督者 JWT（typ=USER，7 天）")
    @PostMapping("/login")
    public Result<LoginResp> login(@Valid @RequestBody LoginReq req) {
        return Result.ok(authService.login(req.username(), req.password()));
    }

    /** 长辈平板配对：6 位码换长辈短令牌（免注册，一次性）。 */
    @PostMapping("/elder-code")
    public Result<LoginResp> elderCode(@RequestBody Map<String, String> req) {
        String code = req.get("code");
        if (code == null || !code.matches("\\d{6}")) {
            throw new dev.anshi.common.BizException(dev.anshi.common.ErrorCode.PARAM_INVALID, "配对码须为 6 位数字");
        }
        Long elderId = pairCodeService.exchange(code);
        String token = jwtService.issueElderToken(elderId);
        return Result.ok(new LoginResp(token, null, "长辈 · " + elderId));
    }
}
