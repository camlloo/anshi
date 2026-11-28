package dev.anshi.medication.intake;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.anshi.notify.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * 草稿暂存（I-1）：**只进 Redis（TTL 24h），不落正式表**——草稿是 AI 建议不是业务事实，
 * 确认（人做决定）后才进 t_medication。
 */
@Component
@RequiredArgsConstructor
public class DraftStore {

    private static final String KEY_PREFIX = "anshi:intake:draft:";
    private static final Duration TTL = Duration.ofHours(24);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public String save(MedicationDraft draft) {
        String draftId = UUID.randomUUID().toString();
        redis.opsForValue().set(KEY_PREFIX + draftId,
                Json.write(Map.of(
                        "name", nullSafe(draft.name()),
                        "spec", nullSafe(draft.spec()),
                        "doseText", nullSafe(draft.doseText()),
                        "usage", nullSafe(draft.usage()))),
                TTL);
        return draftId;
    }

    /** @return 草稿；不存在/过期返回 null。 */
    public MedicationDraft load(String draftId) {
        String json = redis.opsForValue().get(KEY_PREFIX + draftId);
        if (json == null) {
            return null;
        }
        try {
            Map<String, String> map = objectMapper.readValue(json,
                    new com.fasterxml.jackson.core.type.TypeReference<>() {
                    });
            return new MedicationDraft(map.get("name"), map.get("spec"),
                    map.get("doseText"), map.get("usage"));
        } catch (Exception e) {
            return null;
        }
    }

    public void delete(String draftId) {
        redis.delete(KEY_PREFIX + draftId);
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
