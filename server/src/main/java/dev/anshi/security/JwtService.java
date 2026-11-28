package dev.anshi.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Date;

/**
 * 双角色 JWT（docs/API.md 鉴权设计）：
 * - 监督者令牌 typ=USER，绑定 userId，7 天；
 * - 长辈端短令牌 typ=ELDER，只绑定单个 elder_id（手机丢失不影响其他档案），12 小时。
 * 签发与校验都走注入的 Clock —— 虚拟时钟下可做"令牌过期"时间旅行测试。
 */
@Service
public class JwtService {

    public enum TokenType {USER, ELDER}

    /** 认证主体：监督者令牌只有 userId；长辈令牌只有 elderId（2202 越权校验的依据）。 */
    public record AuthPrincipal(Long userId, Long elderId, TokenType type) {
        public boolean isElder() {
            return type == TokenType.ELDER;
        }
    }

    private final SecretKey key;
    private final Duration userTtl;
    private final Duration elderTtl;
    private final Clock clock;

    public JwtService(JwtProperties props, Clock clock) {
        this.key = Keys.hmacShaKeyFor(props.secret().getBytes(StandardCharsets.UTF_8));
        this.userTtl = Duration.ofDays(props.userTokenDays());
        this.elderTtl = Duration.ofHours(props.elderTokenHours());
        this.clock = clock;
    }

    public String issueUserToken(Long userId) {
        return issue(userId, null, TokenType.USER, userTtl);
    }

    /** 长辈端短令牌：不与任何 user 账号关联，只绑定 elder_id。 */
    public String issueElderToken(Long elderId) {
        return issue(null, elderId, TokenType.ELDER, elderTtl);
    }

    /** 校验并解析；过期/签名不符/格式非法分别抛 ExpiredJwtException 等 JwtException 子类。
     *  过期判定也走注入的 Clock（jjwt 默认看系统时间，不注入则时间旅行测试必失败）。 */
    public AuthPrincipal parse(String token) {
        Claims claims = Jwts.parser()
                .clock(() -> Date.from(clock.instant())) // 适配 io.jsonwebtoken.Clock（函数式接口）
                .verifyWith(key).build()
                .parseSignedClaims(token).getPayload();
        String typ = claims.get("typ", String.class);
        if (TokenType.ELDER.name().equals(typ)) {
            return new AuthPrincipal(null, numOf(claims.get("eid")), TokenType.ELDER);
        }
        return new AuthPrincipal(numOf(claims.get("uid")), null, TokenType.USER);
    }

    private String issue(Long userId, Long elderId, TokenType type, Duration ttl) {
        var builder = Jwts.builder()
                .claim("typ", type.name())
                .issuedAt(Date.from(clock.instant()))
                .expiration(Date.from(clock.instant().plus(ttl)))
                .signWith(key, Jwts.SIG.HS256);
        if (type == TokenType.ELDER) {
            builder.claim("eid", elderId);
        } else {
            builder.subject(String.valueOf(userId)).claim("uid", userId);
        }
        return builder.compact();
    }

    /** jjwt 对小数值会反序列化成 Integer，统一转 Long。 */
    private static Long numOf(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
