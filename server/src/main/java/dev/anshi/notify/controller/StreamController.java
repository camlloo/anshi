package dev.anshi.notify.controller;

import dev.anshi.notify.DoseEventStream;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 监督者控制台实时流：订阅 dose_taken / dose_missed / dose_escalated / dose_skipped / plan_expired。 */
@RestController
public class StreamController {

    private final DoseEventStream eventStream;

    public StreamController(DoseEventStream eventStream) {
        this.eventStream = eventStream;
    }

    @GetMapping("/api/stream")
    public SseEmitter stream() {
        return eventStream.subscribe();
    }
}
