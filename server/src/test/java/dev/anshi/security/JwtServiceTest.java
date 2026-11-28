package dev.anshi.security;

import dev.anshi.config.VirtualClock;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtServiceTest {

    /** ≥32 字节的测试密钥（HS256 要求）。 */
    private static final String SECRET = "unit-test-secret-0123456789abcdef-0123456789abcdef";

    private VirtualClock clock() {
        return new VirtualClock(Instant.parse("2026-01-01T00:00:00Z"), ZoneId.of("UTC"));
    }

    @Test
    void userTokenRoundTrip() {
        JwtService service = new JwtService(new JwtProperties(SECRET, 7, 12), clock());

        JwtService.AuthPrincipal principal = service.parse(service.issueUserToken(42L));

        assertEquals(JwtService.TokenType.USER, principal.type());
        assertEquals(42L, principal.userId());
        assertNull(principal.elderId());
    }

    @Test
    void elderTokenRoundTrip() {
        JwtService service = new JwtService(new JwtProperties(SECRET, 7, 12), clock());

        JwtService.AuthPrincipal principal = service.parse(service.issueElderToken(7L));

        assertEquals(JwtService.TokenType.ELDER, principal.type());
        assertEquals(7L, principal.elderId());
        assertNull(principal.userId());
    }

    @Test
    void tokenExpiresByClockTravel() {
        VirtualClock virtualClock = clock();
        JwtService service = new JwtService(new JwtProperties(SECRET, 7, 12), virtualClock);
        String token = service.issueUserToken(1L);

        virtualClock.advance(Duration.ofDays(8)); // 用户令牌 TTL 7 天

        assertThrows(ExpiredJwtException.class, () -> service.parse(token));
    }

    @Test
    void tamperedTokenRejected() {
        JwtService service = new JwtService(new JwtProperties(SECRET, 7, 12), clock());
        String token = service.issueUserToken(1L);

        // 改掉末位一个字符：签名校验必然失败
        String tampered = token.substring(0, token.length() - 1)
                + (token.endsWith("A") ? "B" : "A");

        assertThrows(JwtException.class, () -> service.parse(tampered));
    }
}
