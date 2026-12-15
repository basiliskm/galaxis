package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.model.converter.ApplicationStatusConverter;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "applications")
public class Application extends AbstractEntity {
    private static final String CODE = "Application";
    public static final String CV_CONTENT_TYPE = "application/pdf";
    public static final long MAX_CV_BYTES = 5L * 1024 * 1024;
    public static final int MAX_COVER_LETTER_LENGTH = 5000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, columnDefinition = "BINARY(16)")
    private UUID uuid = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "posting_id", nullable = false, updatable = false)
    private JobPosting posting;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "candidate_id", nullable = false, updatable = false)
    private User candidate;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @Convert(converter = ApplicationStatusConverter.class)
    @Column(name = "status_id", nullable = false)
    private ApplicationStatus status;

    @Column(name = "cover_letter", columnDefinition = "TEXT", updatable = false)
    private String coverLetter;

    @Getter(AccessLevel.NONE)
    @Column(name = "cv_file_name", updatable = false)
    private String cvFileName;

    @Getter(AccessLevel.NONE)
    @Column(name = "cv_content_type", length = 100, updatable = false)
    private String cvContentType;

    @Getter(AccessLevel.NONE)
    @Column(name = "cv_size_bytes", updatable = false)
    private Long cvSizeBytes;

    @Getter(AccessLevel.NONE)
    @Column(name = "cv_storage_path", length = 500, updatable = false)
    private String cvStoragePath;

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "application", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("changedAt ASC, id ASC")
    private List<ApplicationStatusChange> statusChanges = new ArrayList<>();

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "application", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("roundNumber ASC")
    private List<Interview> interviews = new ArrayList<>();

    // ο υποψήφιος κάνει αίτηση

    public static Application apply(User candidate, JobPosting posting, StoredFile cv, String coverLetter,
                                    LocalDate today)
            throws EntityNotAuthorizedException, EntityInvalidStateException, EntityInvalidArgumentException {
        if (candidate == null || !candidate.hasRole(Role.CANDIDATE)) {
            throw new EntityNotAuthorizedException(CODE, "Only candidates can apply for a job");
        }
        if (!posting.isAcceptingApplications(today)) {
            throw new EntityInvalidStateException(CODE, "This job posting is not accepting applications");
        }
        requireValidCv(cv);
        if (coverLetter != null && coverLetter.strip().length() > MAX_COVER_LETTER_LENGTH) {
            throw new EntityInvalidArgumentException(CODE, "The cover letter must be at most "
                    + MAX_COVER_LETTER_LENGTH + " characters");
        }

        Application application = new Application();
        application.candidate = candidate;
        application.posting = posting;
        application.company = posting.getCompany();
        application.coverLetter = coverLetter == null || coverLetter.isBlank() ? null : coverLetter.strip();
        application.cvFileName = cv.fileName();
        application.cvContentType = cv.contentType();
        application.cvSizeBytes = cv.sizeBytes();
        application.cvStoragePath = cv.storagePath();
        application.status = ApplicationStatus.SUBMITTED;
        application.statusChanges.add(new ApplicationStatusChange(application, null, ApplicationStatus.SUBMITTED,
                candidate, null));
        return application;
    }

    // ενέργειες της εταιρείας

    public void screen(RecruiterProfile actor, String comment)
            throws EntityNotAuthorizedException, EntityInvalidStateException {
        requireCompanyMember(actor);
        moveTo(ApplicationStatus.SCREENING, actor.getUser(), comment);
    }

    public Interview scheduleInterview(RecruiterProfile actor, Instant scheduledAt, String location, String notes,
                                       Instant now)
            throws EntityNotAuthorizedException, EntityInvalidStateException, EntityInvalidArgumentException {
        requireCompanyMember(actor);
        ensureCanMoveTo(ApplicationStatus.INTERVIEW);
        if (scheduledAt == null || !scheduledAt.isAfter(now)) {
            throw new EntityInvalidArgumentException(CODE, "An interview must be scheduled in the future");
        }
        Interview interview = new Interview(this, interviews.size() + 1, scheduledAt, location, notes, actor.getUser());
        interviews.add(interview);
        moveTo(ApplicationStatus.INTERVIEW, actor.getUser(), null);
        return interview;
    }

    public void makeOffer(RecruiterProfile actor, long hired, long openOffers, String comment)
            throws EntityNotAuthorizedException, EntityInvalidStateException {
        requireCompanyMember(actor);
        ensureCanMoveTo(ApplicationStatus.OFFERED);
        if (hired + openOffers >= posting.getOpenings()) {
            throw new EntityInvalidStateException(CODE, "Every opening is already taken by a hire or an open offer");
        }
        moveTo(ApplicationStatus.OFFERED, actor.getUser(), comment);
    }

    public void reject(RecruiterProfile actor, String comment)
            throws EntityNotAuthorizedException, EntityInvalidStateException, EntityInvalidArgumentException {
        requireCompanyMember(actor);
        ensureCanMoveTo(ApplicationStatus.REJECTED);
        if (comment == null || comment.isBlank()) {
            throw new EntityInvalidArgumentException(CODE, "Tell the candidate why the application was rejected");
        }
        moveTo(ApplicationStatus.REJECTED, actor.getUser(), comment);
    }

    // ενέργειες του υποψηφίου

    public void acceptOffer(User actor, String comment)
            throws EntityNotAuthorizedException, EntityInvalidStateException {
        requireCandidate(actor);
        moveTo(ApplicationStatus.HIRED, actor, comment);
    }

    public void declineOffer(User actor, String comment)
            throws EntityNotAuthorizedException, EntityInvalidStateException {
        requireCandidate(actor);
        moveTo(ApplicationStatus.DECLINED, actor, comment);
    }

    public void withdraw(User actor, String comment)
            throws EntityNotAuthorizedException, EntityInvalidStateException {
        requireCandidate(actor);
        moveTo(ApplicationStatus.WITHDRAWN, actor, comment);
    }

    // αυτόματα, από το service

    public void rejectBecausePositionFilled() {
        if (status.canMoveTo(ApplicationStatus.REJECTED)) {
            record(ApplicationStatus.REJECTED, null, null);
        }
    }

    // Ο λογαριασμός του υποψηφίου διαγράφεται: η ανοιχτή αίτηση κλείνει σαν να την απέσυρε ο ίδιος.
    public void closeBecauseCandidateDeleted() {
        if (status.canMoveTo(ApplicationStatus.WITHDRAWN)) {
            record(ApplicationStatus.WITHDRAWN, candidate, null);
        } else if (status.canMoveTo(ApplicationStatus.DECLINED)) {
            record(ApplicationStatus.DECLINED, candidate, null);
        }
    }

    // ερωτήσεις

    public boolean isActive() {
        return status.isActive();
    }

    public boolean isCandidate(User user) {
        return candidate.equals(user);
    }

    // Κενό όταν ο λογαριασμός του υποψηφίου έχει διαγραφεί.
    public StoredFile getCv() {
        return cvStoragePath == null ? null : new StoredFile(cvFileName, cvContentType, cvSizeBytes, cvStoragePath);
    }

    public List<ApplicationStatusChange> getStatusChanges() {
        return List.copyOf(statusChanges);
    }

    public List<Interview> getInterviews() {
        return List.copyOf(interviews);
    }

    // βοηθητικά

    private static void requireValidCv(StoredFile cv) throws EntityInvalidArgumentException {
        if (cv == null) {
            throw new EntityInvalidArgumentException(CODE, "A CV is required");
        }
        if (!CV_CONTENT_TYPE.equalsIgnoreCase(cv.contentType())) {
            throw new EntityInvalidArgumentException(CODE, "The CV must be a PDF file");
        }
        if (cv.sizeBytes() > MAX_CV_BYTES) {
            throw new EntityInvalidArgumentException(CODE, "The CV must be at most 5 MB");
        }
    }

    private void moveTo(ApplicationStatus next, User actor, String comment) throws EntityInvalidStateException {
        ensureCanMoveTo(next);
        record(next, actor, comment);
    }

    private void record(ApplicationStatus next, User actor, String comment) {
        statusChanges.add(new ApplicationStatusChange(this, status, next, actor, comment));
        status = next;
    }

    private void ensureCanMoveTo(ApplicationStatus next) throws EntityInvalidStateException {
        if (!status.canMoveTo(next)) {
            throw new EntityInvalidStateException(CODE, "An application cannot move from " + status + " to " + next);
        }
    }

    private void requireCompanyMember(RecruiterProfile actor) throws EntityNotAuthorizedException {
        if (actor == null || !company.equals(actor.getCompany())) {
            throw new EntityNotAuthorizedException(CODE, "Only recruiters of the hiring company can do this");
        }
    }

    private void requireCandidate(User actor) throws EntityNotAuthorizedException {
        if (!isCandidate(actor)) {
            throw new EntityNotAuthorizedException(CODE, "Only the candidate of this application can do this");
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Application other)) return false;
        return Objects.equals(uuid, other.getUuid());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(uuid);
    }
}
