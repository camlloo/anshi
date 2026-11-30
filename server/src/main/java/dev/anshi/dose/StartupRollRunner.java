package dev.anshi.dose;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动补偿：应用就绪后立即跑一次滚动展开——
 * 跨天停机（错过 00:30 cron）或重启后，今天的服药单无需等到次日也能补齐。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StartupRollRunner implements ApplicationRunner {

    private final RollingExpandJob rollingJob;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int inserted = rollingJob.runOnce();
            log.info("启动补偿滚动展开：新物化 {} 条 dose", inserted);
        } catch (Exception e) {
            // 中间件未就绪等场景不阻断启动；对账与次日滚动会兜底
            log.warn("启动补偿滚动展开失败（将在下次调度重试）: {}", e.getMessage());
        }
    }
}
