package gr.aueb.cf.galaxis.repository;

import gr.aueb.cf.galaxis.model.Notification;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    // Η νεότερη πρώτη· με id για ίδια ώρα, ώστε οι σελίδες να μην αλλάζουν σειρά.
    @EntityGraph(attributePaths = { "posting", "posting.company", "application", "application.candidate", "interview" })
    @Query("SELECT n FROM Notification n WHERE n.user = :user ORDER BY n.createdAt DESC, n.id DESC")
    Page<Notification> findAllOf(@Param("user") User user, Pageable pageable);

    @EntityGraph(attributePaths = { "posting", "posting.company", "application", "application.candidate", "interview" })
    @Query("SELECT n FROM Notification n WHERE n.user = :user AND n.readAt IS NULL ORDER BY n.createdAt DESC, n.id DESC")
    Page<Notification> findUnreadOf(@Param("user") User user, Pageable pageable);

    @EntityGraph(attributePaths = { "posting", "posting.company", "application", "application.candidate", "interview" })
    Optional<Notification> findByUuidAndUser(UUID uuid, User user);

    long countByUserAndReadAtIsNull(User user);

    @Modifying
    // Μαζική αλλαγή χωρίς το auditing του JPA: το updated / updated_by τα γράφουμε εδώ.
    @Query("""
            UPDATE Notification n SET n.readAt = :now, n.updatedAt = :now, n.updatedBy = :#{#user.id}
            WHERE n.user = :user AND n.readAt IS NULL""")
    int markAllRead(@Param("user") User user, @Param("now") Instant now);
}
