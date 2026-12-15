package gr.aueb.cf.galaxis.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// Ό,τι ορίζει ο καθένας μόνο για τον εαυτό του: σίγαση, διαγραφή για μένα, διαβασμένα ως.
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "conversation_participants")
public class ConversationParticipant extends AbstractEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false, updatable = false)
    private Conversation conversation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(name = "is_muted", nullable = false)
    private boolean muted;

    @Column(name = "cleared_at", columnDefinition = "DATETIME(6)")
    private Instant clearedAt;

    @Column(name = "last_read_at", columnDefinition = "DATETIME(6)")
    private Instant lastReadAt;

    ConversationParticipant(Conversation conversation, User user) {
        this.conversation = conversation;
        this.user = user;
    }

    public void mute(boolean muted) {
        this.muted = muted;
    }

    public void clear(Instant now) {
        this.clearedAt = now;
        readUpTo(now);
    }

    public void readUpTo(Instant moment) {
        if (lastReadAt == null || moment.isAfter(lastReadAt)) {
            lastReadAt = moment;
        }
    }

    // Η συνομιλία φαίνεται μόνο όταν έχει μήνυμα μετά τη διαγραφή του.
    public boolean sees(Instant messageAt) {
        return messageAt != null && (clearedAt == null || messageAt.isAfter(clearedAt));
    }
}
