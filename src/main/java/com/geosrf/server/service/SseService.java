package com.geosrf.server.service;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SseService {

    private final Map<UUID, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(UUID kbId) {
        SseEmitter emitter = new SseEmitter(Long.MAX_VALUE); // Infinite timeout
        
        List<SseEmitter> kbEmitters = emitters.computeIfAbsent(kbId, k -> new ArrayList<>());
        synchronized (kbEmitters) {
            kbEmitters.add(emitter);
        }

        emitter.onCompletion(() -> removeEmitter(kbId, emitter));
        emitter.onTimeout(() -> removeEmitter(kbId, emitter));
        emitter.onError((e) -> removeEmitter(kbId, emitter));

        return emitter;
    }

    public void notify(UUID kbId, Object data) {
        List<SseEmitter> kbEmitters = emitters.get(kbId);
        if (kbEmitters == null) return;

        synchronized (kbEmitters) {
            List<SseEmitter> deadEmitters = new ArrayList<>();
            for (SseEmitter emitter : kbEmitters) {
                try {
                    emitter.send(SseEmitter.event().data(data));
                } catch (IOException e) {
                    deadEmitters.add(emitter);
                }
            }
            kbEmitters.removeAll(deadEmitters);
        }
    }

    private void removeEmitter(UUID kbId, SseEmitter emitter) {
        List<SseEmitter> kbEmitters = emitters.get(kbId);
        if (kbEmitters != null) {
            synchronized (kbEmitters) {
                kbEmitters.remove(emitter);
                if (kbEmitters.isEmpty()) {
                    emitters.remove(kbId);
                }
            }
        }
    }
}
