package dev.anshi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** M0 验收：上下文装配成功 = Flyway 9 表在真实 MySQL 上迁移通过 + MyBatis-Plus/Clock Bean 就绪。 */
@SpringBootTest(properties = "anshi.scheduler.enabled=false")
class AnshiApplicationTests {

    @Autowired
    Clock clock;
    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void contextLoads() {
    }

    @Test
    void flywayCreatedNineTables() {
        // 排除 Flyway 自己的 schema 历史表，业务表应恰好 9 张
        Integer tables = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.tables where table_schema = database() and table_name <> 'flyway_schema_history'",
                Integer.class);
        assertEquals(9, tables);
    }

    @Test
    void clockIsProjectZone() {
        assertNotNull(clock);
        assertEquals(ZoneId.of("Asia/Shanghai"), clock.getZone());
    }
}
