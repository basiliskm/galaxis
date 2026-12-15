package gr.aueb.cf.galaxis.dto;

import java.time.Instant;

// Η συνομιλία όπως τη βλέπει ο καθένας: ο «άλλος», η σίγασή του, τα αδιάβαστά του, και ως πού διάβασε ο άλλος.
public record ConversationReadOnlyDTO(String uuid, ChatPersonDTO other, ChatCompanyDTO company, boolean recruiter,
                                      boolean muted, long unread, MessageReadOnlyDTO lastMessage, Instant lastMessageAt,
                                      Instant otherReadAt) {
}
