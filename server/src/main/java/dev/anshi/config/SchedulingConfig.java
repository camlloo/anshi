package dev.anshi.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 滚动展开/未来对账等定时任务的开关。 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
