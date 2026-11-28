package dev.anshi.medication.intake;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.RestClient;

import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容协议视觉提供者（GLM-4V / Kimi 等）。
 * 请求：chat/completions + image_url(base64)；响应取 choices[0].message.content。
 * 仅在 anshi.llm.api-key 配置时装配（LlmConfig），任何网络异常向上抛由 IntakeService 降级 2301。
 */
@Slf4j
public class OpenAiVisionProvider implements VisionProvider {

    private static final String PROMPT = """
            你是药品包装照片解析助手。识别图片中的药品信息，只输出一个 JSON 对象，不要输出任何其他文字或 markdown：
            {"name":"药品名","spec":"规格，如 5mg×14片/盒","doseText":"单次剂量展示文本，如 1 片（5mg）","usage":"用法用法用量原文"}
            无法识别的字段给空字符串。""";

    private final RestClient restClient;
    private final String model;

    public OpenAiVisionProvider(String baseUrl, String apiKey, String model) {
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
        this.model = model;
    }

    @Override
    @SuppressWarnings("unchecked")
    public String recognize(byte[] image, String repairHint) {
        String text = PROMPT + (repairHint == null ? "" :
                "\n\n你上一次的输出未通过校验，请严格修正后重新只输出 JSON。校验错误：\n" + repairHint);
        Map<String, Object> body = Map.of(
                "model", model,
                "messages", List.of(Map.of(
                        "role", "user",
                        "content", List.of(
                                Map.of("type", "text", "text", text),
                                Map.of("type", "image_url", "image_url", Map.of(
                                        "url", "data:image/jpeg;base64,"
                                                + Base64.getEncoder().encodeToString(image)))))),
                "temperature", 0.1);
        Map<String, Object> response = restClient.post()
                .uri("/chat/completions")
                .body(body)
                .retrieve()
                .body(Map.class);
        try {
            List<Map<String, Object>> choices = (List<Map<String, Object>>) response.get("choices");
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            String content = String.valueOf(message.get("content"));
            log.info("[OpenAiVision] 返回 {} 字符", content.length());
            return content;
        } catch (Exception e) {
            throw new IllegalStateException("视觉响应格式异常", e);
        }
    }
}
