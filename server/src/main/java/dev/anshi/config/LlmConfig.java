package dev.anshi.config;

import dev.anshi.medication.intake.MockVisionProvider;
import dev.anshi.medication.intake.OpenAiVisionProvider;
import dev.anshi.medication.intake.VisionProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * LLM 装配（I-1：LLM 只做建档草稿解析）。
 * api-key 未配置 → MockProvider（红线：无 key 不阻塞任何开发）；配置 → OpenAI 兼容协议视觉提供者。
 */
@Configuration
public class LlmConfig {

    @Bean
    public VisionProvider visionProvider(
            @Value("${anshi.llm.api-key:}") String apiKey,
            @Value("${anshi.llm.base-url:https://open.bigmodel.cn/api/paas/v4}") String baseUrl,
            @Value("${anshi.llm.vision-model:glm-4v-flash}") String visionModel,
            @Value("${anshi.llm.mock-mode:normal}") String mockMode) {
        if (apiKey == null || apiKey.isBlank()) {
            return new MockVisionProvider(mockMode);
        }
        return new OpenAiVisionProvider(baseUrl, apiKey, visionModel);
    }
}
