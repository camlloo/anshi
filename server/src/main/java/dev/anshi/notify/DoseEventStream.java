package dev.anshi.notify;

import dev.anshi.config.ClockConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * 监督者控制台 SSE 流：订阅 dose_taken / dose_missed / dose_escalated / plan_expired。
 * 保留最近 200 条事件环形缓冲——测试断言"逐条精确匹配"与线上排查共用。
 */
@Service
@RequiredArgsConstructor
public class DoseEventStream {

    private static final int RECENT_CAPACITY = 200;

    private final CopyOnWriteArrayList<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final LinkedBlockingDeque<RecordedEvent> recent = new LinkedBlockingDeque<>(RECENT_CAPACITY);
    private final Clock clock;

    public record RecordedEvent(String event, Object payload, LocalDateTime at) {
    }

    public record DosePayload(Long doseId, Long elderId, String status, Integer escalationStage) {
    }

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L); // 不超时，控制台长连
        emitters.add(emitter);
        Runnable remove = () -> emitters.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        return emitter;
    }

    public void publish(String eventType, Object payload) {
        RecordedEvent recorded = new RecordedEvent(eventType, payload, LocalDateTime.now(clock));
        while (!recent.offerLast(recorded)) {
            recent.pollFirst();
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name(eventType).data(payload));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }

    public List<RecordedEvent> recentEvents() {
        return List.copyOf(recent);
    }

    /** 项目统一时区（供测试断言）。 */
    public static java.time.ZoneId zone() {
        return ClockConfig.ZONE;
    }
}
