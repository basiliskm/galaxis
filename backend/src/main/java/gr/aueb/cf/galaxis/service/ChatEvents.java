package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.dto.ChatEventDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

// Οι ανοιχτές συνδέσεις (Server-Sent Events) κάθε χρήστη, μία ανά καρτέλα. Τα events φεύγουν μόνο μετά το commit.
@Component
@Slf4j
public class ChatEvents {
    static final long TIMEOUT_MILLIS = Duration.ofMinutes(30).toMillis();

    private final Map<Long, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long userId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MILLIS);
        emitters.computeIfAbsent(userId, id -> new CopyOnWriteArraySet<>()).add(emitter);
        emitter.onCompletion(() -> remove(userId, emitter));
        emitter.onTimeout(() -> remove(userId, emitter));
        emitter.onError(e -> remove(userId, emitter));
        send(userId, emitter, SseEmitter.event().name("ready").data("{}"));
        return emitter;
    }

    // Μετά την αποσύνδεση ή την απενεργοποίηση, καμία ανοιχτή σύνδεση δεν μένει.
    public void disconnect(Long userId) {
        Set<SseEmitter> open = emitters.remove(userId);
        if (open != null) {
            open.forEach(SseEmitter::complete);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(ChatEvent event) {
        Set<SseEmitter> open = emitters.get(event.userId());
        if (open == null) {
            return;
        }
        for (SseEmitter emitter : open) {
            send(event.userId(), emitter, SseEmitter.event().name(event.name()).data(event.payload()));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(Disconnect event) {
        disconnect(event.userId());
    }

    // Χωρίς κίνηση, proxies και browsers κλείνουν τη σύνδεση.
    @Scheduled(fixedDelay = 25_000)
    public void heartbeat() {
        emitters.forEach((userId, open) ->
                open.forEach(emitter -> send(userId, emitter, SseEmitter.event().comment("ping"))));
    }

    int openConnections(Long userId) {
        Set<SseEmitter> open = emitters.get(userId);
        return open == null ? 0 : open.size();
    }

    private void send(Long userId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            remove(userId, emitter);
            emitter.completeWithError(e);
        }
    }

    private void remove(Long userId, SseEmitter emitter) {
        emitters.computeIfPresent(userId, (id, open) -> {
            open.remove(emitter);
            return open.isEmpty() ? null : open;
        });
    }

    public record ChatEvent(Long userId, String name, ChatEventDTO payload) {
    }

    public record Disconnect(Long userId) {
    }
}
