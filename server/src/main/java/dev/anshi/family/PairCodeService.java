package dev.anshi.family;

import dev.anshi.common.BizException;
import dev.anshi.common.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;

/**
 * 长辈平板配对码：长辈输入 6 位码换短令牌（免注册，API.md auth 段）。
 * - 码 TTL 10 分钟，一次性（兑换即作废）；
 * - 双键映射：code→elderId（兑换）与 elderId→code（查询当前有效码）。
 */
@Service
@RequiredArgsConstructor
public class PairCodeService {

    static final Duration TTL = Duration.ofMinutes(10);
    static final String CODE_KEY = "anshi:pair:";
    static final String ELDER_KEY = "anshi:pair-elder:";

    private final StringRedisTemplate redis;
    private final SecureRandom random = new SecureRandom();

    public record PairCode(String code, long expiresInSeconds) {
    }

    /** 取当前有效码；没有则生成一个。 */
    public PairCode current(Long elderId) {
        String existing = redis.opsForValue().get(ELDER_KEY + elderId);
        if (existing != null && Boolean.TRUE.equals(redis.hasKey(CODE_KEY + existing))) {
            Long ttl = redis.getExpire(ELDER_KEY + elderId);
            return new PairCode(existing, ttl == null ? TTL.toSeconds() : ttl);
        }
        return generate(elderId);
    }

    /** OWNER 主动刷新：作废旧码，生成新码。 */
    public PairCode generate(Long elderId) {
        String old = redis.opsForValue().get(ELDER_KEY + elderId);
        if (old != null) {
            redis.delete(CODE_KEY + old);
        }
        String code = "%06d".formatted(random.nextInt(1_000_000));
        redis.opsForValue().set(CODE_KEY + code, String.valueOf(elderId), TTL);
        redis.opsForValue().set(ELDER_KEY + elderId, code, TTL);
        return new PairCode(code, TTL.toSeconds());
    }

    /** 兑换：码换长辈短令牌的依据；一次性，兑换后作废。 */
    public Long exchange(String code) {
        String elderId = redis.opsForValue().get(CODE_KEY + code);
        if (elderId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "配对码无效或已过期");
        }
        redis.delete(CODE_KEY + code);
        redis.delete(ELDER_KEY + elderId);
        return Long.valueOf(elderId);
    }
}
