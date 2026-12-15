package gr.aueb.cf.galaxis.dto;

import java.time.Instant;

// Ό,τι στέλνει ο server ζωντανά: νέο μήνυμα (message), «το είδε» (read), αλλαγή στη λίστα (changed).
public record ChatEventDTO(String conversation, MessageReadOnlyDTO message, ChatPersonDTO from, Boolean muted,
                           String reader, Instant readAt) {
    public static ChatEventDTO message(String conversation, MessageReadOnlyDTO message, ChatPersonDTO from, boolean muted) {
        return new ChatEventDTO(conversation, message, from, muted, null, null);
    }

    public static ChatEventDTO read(String conversation, String reader, Instant readAt) {
        return new ChatEventDTO(conversation, null, null, null, reader, readAt);
    }

    public static ChatEventDTO changed(String conversation) {
        return new ChatEventDTO(conversation, null, null, null, null, null);
    }
}
