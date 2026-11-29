package dev.anshi.plan.parse;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.anshi.plan.InvalidSpecException;
import dev.anshi.plan.SpecError;
import dev.anshi.plan.model.ScheduleSpec;

import java.util.List;

/**
 * spec JSON ⇄ ScheduleSpec。独立 ObjectMapper（不依赖 Spring 注入的实例，plan 包保持纯域）：
 * - JavaTimeModule 支持 LocalDate/LocalTime 的 ISO 文本；
 * - FAIL_ON_UNKNOWN_PROPERTIES 保持默认开启：未知字段直接报错，配错早暴露。
 */
public final class SpecParser {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private SpecParser() {
    }

    public static ScheduleSpec parse(String json) {
        try {
            return MAPPER.readValue(json, ScheduleSpec.class);
        } catch (JsonProcessingException e) {
            throw new InvalidSpecException(List.of(
                    new SpecError("spec", "JSON 解析失败: " + e.getOriginalMessage())));
        }
    }

    public static String toJson(ScheduleSpec spec) {
        try {
            return MAPPER.writeValueAsString(spec);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("spec 序列化失败", e);
        }
    }
}
