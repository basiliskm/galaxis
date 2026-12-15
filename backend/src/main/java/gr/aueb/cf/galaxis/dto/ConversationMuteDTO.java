package gr.aueb.cf.galaxis.dto;

import jakarta.validation.constraints.NotNull;

public record ConversationMuteDTO(@NotNull Boolean muted) {
}
