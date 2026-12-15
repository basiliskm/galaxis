package gr.aueb.cf.galaxis.dto;

import java.time.Instant;

public record MessageReadOnlyDTO(long id, String conversation, String sender, boolean mine, String body,
                                 MessageFileDTO file, Instant sentAt) {
}
