package dev.anshi.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 可拨动的虚拟时钟（I-3 "时间旅行测试" 的根）：anshi.clock.mode=virtual 时作为 Clock Bean 注入。
 * 测试/演示中调用 {@link #advance} / {@link #setTo} 推进时间，所有依赖 Clock 的代码随之"穿越"。
 */
public class VirtualClock extends Clock {

    private final ZoneId zone;
    private volatile Instant current;

    public VirtualClock(Instant start, ZoneId zone) {
        this.zone = zone;
        this.current = start;
    }

    /** 推进指定时长。 */
    public void advance(Duration d) {
        current = current.plus(d);
    }

    /** 直接拨到指定时刻。 */
    public void setTo(Instant instant) {
        this.current = instant;
    }

    /** 当前时刻在项目时区下的本地时间（饭点/锚点都在本地时区语义上）。 */
    public LocalDateTime nowLocal() {
        return LocalDateTime.ofInstant(current, zone);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zoneId) {
        return new VirtualClock(current, zoneId);
    }

    @Override
    public Instant instant() {
        return current;
    }
}
