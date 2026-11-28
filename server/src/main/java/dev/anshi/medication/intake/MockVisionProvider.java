package dev.anshi.medication.intake;

import lombok.extern.slf4j.Slf4j;

/**
 * Mock 提供者：无 API key 时的兜底（红线：视觉解析无 key 不阻塞任何开发）。
 * anshi.llm.mock-mode 驱动四种行为，覆盖三道闸的各分支测试：
 * - normal：返回固定 demo 药盒 JSON（schema 合法）
 * - repairable：首轮坏 JSON、带修复提示后返回合法 JSON（修复回路成功案例）
 * - parse-error：始终坏 JSON → 修复回路耗尽 → 2302
 * - provider-down：抛异常 → 2301 降级手动录入
 */
@Slf4j
public class MockVisionProvider implements VisionProvider {

    public static final String MODE_NORMAL = "normal";
    public static final String MODE_REPAIRABLE = "repairable";
    public static final String MODE_PARSE_ERROR = "parse-error";
    public static final String MODE_PROVIDER_DOWN = "provider-down";

    private final String mode;

    public MockVisionProvider(String mode) {
        this.mode = mode == null || mode.isBlank() ? MODE_NORMAL : mode;
    }

    private static final String VALID_JSON = """
            {"name":"苯磺酸氨氯地平片",
             "spec":"5mg×14片/盒",
             "doseText":"1 片（5mg）",
             "usage":"每日一次，早餐后服用"}""";

    @Override
    public String recognize(byte[] image, String repairHint) {
        log.info("[MockVision] mode={} imageBytes={} repairHint={}", mode,
                image == null ? 0 : image.length, repairHint);
        return switch (mode) {
            case MODE_PROVIDER_DOWN -> throw new IllegalStateException("mock: provider unavailable");
            case MODE_PARSE_ERROR -> "{\"name\": ";
            case MODE_REPAIRABLE -> repairHint == null ? "{\"name\": " : VALID_JSON;
            default -> VALID_JSON;
        };
    }
}
