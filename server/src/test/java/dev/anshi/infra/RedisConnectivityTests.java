package dev.anshi.infra;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** M0 验收：Redis（WSL docker redis-stack，密码见 application.yml 默认值）读写连通。 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
class RedisConnectivityTests {

    @Autowired
    StringRedisTemplate redis;

    @Test
    void valueRoundTrip() {
        String key = "anshi:test:" + UUID.randomUUID();
        try {
            redis.opsForValue().set(key, "hello", Duration.ofSeconds(60));
            assertEquals("hello", redis.opsForValue().get(key));
        } finally {
            redis.delete(key);
        }
        assertNull(redis.opsForValue().get(key));
    }
}
