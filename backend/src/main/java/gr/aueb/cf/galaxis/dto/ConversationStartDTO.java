package gr.aueb.cf.galaxis.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

// Ο recruiter ανοίγει συνομιλία από μια αίτηση στην εταιρεία του.
public record ConversationStartDTO(@NotNull UUID applicationUuid) {
}
