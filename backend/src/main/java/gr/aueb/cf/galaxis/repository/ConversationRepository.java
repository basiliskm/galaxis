package gr.aueb.cf.galaxis.repository;

import gr.aueb.cf.galaxis.model.Conversation;
import gr.aueb.cf.galaxis.model.ConversationParticipant;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    @EntityGraph(attributePaths = { "recruiter", "candidate", "company", "participants" })
    Optional<Conversation> findByUuid(UUID uuid);

    Optional<Conversation> findByRecruiterAndCandidate(User recruiter, User candidate);

    // Οι συνομιλίες που βλέπει ο χρήστης: με μήνυμα μετά τη δική του διαγραφή, η πιο πρόσφατη πρώτη.
    @Query("""
            SELECT p FROM ConversationParticipant p
            JOIN FETCH p.conversation c JOIN FETCH c.recruiter JOIN FETCH c.candidate JOIN FETCH c.company
            WHERE p.user = :user AND c.lastMessageAt IS NOT NULL
              AND (p.clearedAt IS NULL OR c.lastMessageAt > p.clearedAt)
            ORDER BY c.lastMessageAt DESC""")
    List<ConversationParticipant> findVisibleTo(@Param("user") User user);

    List<Conversation> findAllByRecruiterOrCandidate(User recruiter, User candidate);
}
