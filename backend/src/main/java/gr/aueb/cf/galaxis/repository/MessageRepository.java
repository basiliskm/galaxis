package gr.aueb.cf.galaxis.repository;

import gr.aueb.cf.galaxis.model.Conversation;
import gr.aueb.cf.galaxis.model.Message;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface MessageRepository extends JpaRepository<Message, Long> {
    // Τα μηνύματα μετά τη διαγραφή του χρήστη, από το πιο πρόσφατο προς τα πίσω (before = σελίδα πιο παλιά).
    @EntityGraph(attributePaths = "sender")
    @Query("""
            SELECT m FROM Message m
            WHERE m.conversation = :conversation
              AND (:after IS NULL OR m.createdAt > :after)
              AND (:before IS NULL OR m.id < :before)
            ORDER BY m.id DESC""")
    List<Message> findPage(@Param("conversation") Conversation conversation, @Param("after") Instant after,
                           @Param("before") Long before, Pageable pageable);

    @EntityGraph(attributePaths = "sender")
    @Query("""
            SELECT m FROM Message m
            WHERE m.id IN (SELECT MAX(l.id) FROM Message l WHERE l.conversation IN :conversations GROUP BY l.conversation)""")
    List<Message> findLastOf(@Param("conversations") Collection<Conversation> conversations);

    // Αδιάβαστα ανά συνομιλία: του άλλου, μετά το «διαβασμένα ως» και μετά τη διαγραφή.
    @Query("""
            SELECT m.conversation.id AS conversationId, COUNT(m) AS unread
            FROM Message m, ConversationParticipant p
            WHERE p.conversation = m.conversation AND p.user = :user AND m.sender <> :user
              AND (p.lastReadAt IS NULL OR m.createdAt > p.lastReadAt)
              AND (p.clearedAt IS NULL OR m.createdAt > p.clearedAt)
            GROUP BY m.conversation.id""")
    List<UnreadCount> countUnread(@Param("user") User user);

    // V34: οι συμμετέχοντες με αδιάβαστο μήνυμα του άλλου, παλιότερο από το cutoff και όχι ακόμη κριμένο για email.
    @Query("""
            SELECT DISTINCT p.id
            FROM Message m, ConversationParticipant p
            WHERE p.conversation = m.conversation AND m.sender <> p.user AND p.muted = false AND m.createdAt <= :cutoff
              AND (p.lastReadAt IS NULL OR m.createdAt > p.lastReadAt)
              AND (p.clearedAt IS NULL OR m.createdAt > p.clearedAt)
              AND (p.mailCheckedAt IS NULL OR m.createdAt > p.mailCheckedAt)""")
    List<Long> findParticipantsToMail(@Param("cutoff") Instant cutoff);

    // Τα μηνύματα του άλλου μετά από μια στιγμή, τα παλιότερα πρώτα.
    @Query("""
            SELECT m FROM Message m
            WHERE m.conversation = :conversation AND m.sender <> :user AND m.createdAt > :after
            ORDER BY m.createdAt ASC, m.id ASC""")
    List<Message> findFromOtherAfter(@Param("conversation") Conversation conversation, @Param("user") User user,
                                     @Param("after") Instant after);

    @Query("""
            SELECT COUNT(DISTINCT m.conversation.id)
            FROM Message m, ConversationParticipant p
            WHERE p.conversation = m.conversation AND p.user = :user AND m.sender <> :user AND p.muted = false
              AND (p.lastReadAt IS NULL OR m.createdAt > p.lastReadAt)
              AND (p.clearedAt IS NULL OR m.createdAt > p.clearedAt)""")
    long countUnreadConversations(@Param("user") User user);

    @Query("SELECT m.fileStoragePath FROM Message m WHERE m.conversation = :conversation AND m.createdAt <= :upTo "
            + "AND m.fileStoragePath IS NOT NULL")
    List<String> findFilesUpTo(@Param("conversation") Conversation conversation, @Param("upTo") Instant upTo);

    @Modifying
    @Query("DELETE FROM Message m WHERE m.conversation = :conversation AND m.createdAt <= :upTo")
    int deleteUpTo(@Param("conversation") Conversation conversation, @Param("upTo") Instant upTo);

    boolean existsByConversation(Conversation conversation);

    interface UnreadCount {
        Long getConversationId();

        long getUnread();
    }
}
