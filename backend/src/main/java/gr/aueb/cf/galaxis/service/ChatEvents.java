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
// Από το V33 περνούν από εδώ και οι ειδοποιήσεις (notification / notifications).
@Component
@Slf4j
public class ChatEvents {
    static final long TIMEOUT_MILLIS = Duration.ofMinutes(30).toMillis();
    // νέα ειδοποίηση, με την ειδοποίηση· «διαβάστηκαν», για τις άλλες καρτέλες του ίδιου χρήστη
    public static final String NOTIFICATION = "notification";
    public static final String NOTIFICATIONS_READ = "notifications";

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
        push(event.userId(), event.name(), event.payload());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(NotificationEvent event) {
        push(event.userId(), event.name(), event.payload());
    }

    private void push(Long userId, String name, Object payload) {
        Set<SseEmitter> open = emitters.get(userId);
        if (open == null) {
            return;
        }
        for (SseEmitter emitter : open) {
            send(userId, emitter, SseEmitter.event().name(name).data(payload));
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

    // «Μέσα στην εφαρμογή»: έστω μία ανοιχτή καρτέλα (V34: τότε δεν φεύγει email).
    public boolean isOnline(Long userId) {
        return openConnections(userId) > 0;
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

    // payload: NotificationReadOnlyDTO για το notification, κενό αντικείμενο για το notifications.
    public record NotificationEvent(Long userId, String name, Object payload) {
    }
}
