package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.model.converter.ApplicationStatusConverter;
import gr.aueb.cf.galaxis.model.converter.NotificationTypeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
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
import java.util.Objects;
import java.util.UUID;

// Μία ειδοποίηση για έναν παραλήπτη (V33). Κρατά μόνο τι συνέβη· το κείμενο το φτιάχνει η οθόνη.
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "notifications")
public class Notification extends AbstractEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, columnDefinition = "BINARY(16)")
    private UUID uuid = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Convert(converter = NotificationTypeConverter.class)
    @Column(name = "type_id", nullable = false, updatable = false)
    private NotificationType type;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "posting_id", nullable = false, updatable = false)
    private JobPosting posting;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "application_id", updatable = false)
    private Application application;

    // η κατάσταση τη στιγμή της ειδοποίησης, όχι η σημερινή της αίτησης
    @Convert(converter = ApplicationStatusConverter.class)
    @Column(name = "status_id", updatable = false)
    private ApplicationStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interview_id", updatable = false)
    private Interview interview;

    @Column(name = "read_at", columnDefinition = "DATETIME(6)")
    private Instant readAt;

    // Πότε κρίθηκε για email (V34), είτε έφυγε είτε όχι.
    @Column(name = "mail_checked_at", columnDefinition = "DATETIME(6)")
    private Instant mailCheckedAt;

    private Notification(User user, NotificationType type, JobPosting posting, Application application,
                         ApplicationStatus status, Interview interview) {
        this.user = Objects.requireNonNull(user);
        this.type = Objects.requireNonNull(type);
        this.posting = Objects.requireNonNull(posting);
        this.application = application;
        this.status = status;
        this.interview = interview;
    }

    // status: η κατάσταση τη στιγμή του γεγονότος, όχι όποια έχει η αίτηση όταν γραφτεί η ειδοποίηση.
    public static Notification aboutApplication(User user, NotificationType type, Application application,
                                                ApplicationStatus status, Interview interview) {
        return new Notification(user, type, application.getPosting(), application, status, interview);
    }

    public static Notification aboutPosting(User user, NotificationType type, JobPosting posting) {
        return new Notification(user, type, posting, null, null, null);
    }

    public boolean isRead() {
        return readAt != null;
    }

    public void mailChecked(Instant now) {
        mailCheckedAt = now;
    }

    public void markRead(Instant now) {
        if (readAt == null) {
            readAt = now;
        }
    }
}
