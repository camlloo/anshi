package dev.anshi.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;

/** JWT 配置。secret 生产环境必须通过环境变量覆盖。 */
@ConfigurationProperties(prefix = "anshi.jwt")
public record JwtProperties(String secret, int userTokenDays, int elderTokenHours) {

    public JwtProperties {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("anshi.jwt.secret 至少 32 字节（HS256 要求）");
        }
    }
}
