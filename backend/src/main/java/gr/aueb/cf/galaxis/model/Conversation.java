package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import org.hibernate.annotations.BatchSize;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

// Μία συνομιλία ανά ζευγάρι recruiter - υποψηφίου (V32). Την ξεκινά μόνο ο recruiter· μετά γράφουν και οι δύο.
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "conversations")
public class Conversation extends AbstractEntity {
    public static final int MAX_BODY_LENGTH = 4000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, columnDefinition = "BINARY(16)")
    private UUID uuid = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recruiter_id", nullable = false, updatable = false)
    private User recruiter;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_id", nullable = false, updatable = false)
    private User candidate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @Column(name = "last_message_at", columnDefinition = "DATETIME(6)")
    private Instant lastMessageAt;

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "conversation", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private List<ConversationParticipant> participants = new ArrayList<>();

    public Conversation(User recruiter, User candidate, Company company) {
        this.recruiter = Objects.requireNonNull(recruiter);
        this.candidate = Objects.requireNonNull(candidate);
        this.company = Objects.requireNonNull(company);
        participants.add(new ConversationParticipant(this, recruiter));
        participants.add(new ConversationParticipant(this, candidate));
    }

    public boolean isParticipant(User user) {
        return user != null && (recruiter.equals(user) || candidate.equals(user));
    }

    public User otherThan(User user) {
        return recruiter.equals(user) ? candidate : recruiter;
    }

    public ConversationParticipant participant(User user) throws EntityNotFoundException {
        return participants.stream()
                .filter(p -> p.getUser().equals(user))
                .findFirst()
                .orElseThrow(() -> new EntityNotFoundException("Conversation", "Conversation " + uuid + " not found"));
    }

    public List<ConversationParticipant> getParticipants() {
        return List.copyOf(participants);
    }

    public Message send(User sender, String body, StoredFile file)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        participant(sender);
        String text = body == null || body.isBlank() ? null : body.strip();
        if (text == null && file == null) {
            throw new EntityInvalidArgumentException("Message", "A message needs text or a file");
        }
        if (text != null && text.length() > MAX_BODY_LENGTH) {
            throw new EntityInvalidArgumentException("Message", "A message can have at most 4000 characters");
        }
        return new Message(this, sender, text, file);
    }

    // Μετά την αποθήκευση: η ώρα του μηνύματος γίνεται η ώρα της συνομιλίας, και ο αποστολέας το έχει διαβάσει.
    public void delivered(Message message) throws EntityNotFoundException {
        Instant sentAt = message.getSentAt();
        lastMessageAt = sentAt;
        participant(message.getSender()).readUpTo(sentAt);
    }

    // Και οι δύο την έχουν διαγράψει: ό,τι είναι πριν από την πιο παλιά διαγραφή δεν το βλέπει κανείς.
    public Instant clearedForBoth() {
        Instant earliest = null;
        for (ConversationParticipant p : participants) {
            if (p.getClearedAt() == null) {
                return null;
            }
            earliest = earliest == null || p.getClearedAt().isBefore(earliest) ? p.getClearedAt() : earliest;
        }
        return earliest;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Conversation other)) return false;
        return Objects.equals(uuid, other.getUuid());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(uuid);
    }
}
