package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.Interview;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.Notification;
import gr.aueb.cf.galaxis.model.NotificationType;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.NotificationRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

// Οι ειδοποιήσεις του κέντρου (V33, docs/02 §29).
// Ο υποψήφιος μαθαίνει ό,τι κάνει η εταιρεία· η εταιρεία (όλοι οι ενεργοί recruiters της) ό,τι κάνει ο υποψήφιος.
//
// Γράφονται ΜΕΤΑ το commit της ενέργειας, σε δική τους συναλλαγή, και όχι μέσα της: το INSERT με foreign key
// προς την αγγελία παίρνει shared lock στη γραμμή της, και δύο ταυτόχρονες προτάσεις για την τελευταία θέση
// κολλούσαν η μία στην άλλη στο version bump (deadlock αντί για το 409 του optimistic locking, docs/01 §3.6).
// Αν η ενέργεια αποτύχει, καμία ειδοποίηση· αν αποτύχει η ειδοποίηση, η ενέργεια μένει.
@Slf4j
@Component
@RequiredArgsConstructor
public class Notifier {
    private static final Set<ApplicationStatus> TO_CANDIDATE = EnumSet.of(
            ApplicationStatus.SCREENING, ApplicationStatus.INTERVIEW, ApplicationStatus.OFFERED, ApplicationStatus.REJECTED);
    private static final Set<ApplicationStatus> TO_COMPANY = EnumSet.of(
            ApplicationStatus.HIRED, ApplicationStatus.DECLINED, ApplicationStatus.WITHDRAWN);

    private final NotificationRepository notificationRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final ApplicationEventPublisher events;
    private final PlatformTransactionManager transactionManager;
    private final Mapper mapper;

    @PersistenceContext
    private EntityManager entityManager;

    // Ό,τι χρειάζεται για να γραφτεί η ειδοποίηση μετά το commit: μόνο ids, όχι entities της συναλλαγής που έκλεισε.
    public record Pending(Long userId, NotificationType type, Long postingId, Long applicationId,
                          ApplicationStatus status, Long interviewId) {
    }

    public void applicationSubmitted(Application application) {
        for (User recruiter : recruitersOf(application.getCompany())) {
            aboutApplication(recruiter, NotificationType.NEW_APPLICATION, application, null);
        }
    }

    // interview: η συνέντευξη που μόλις ορίστηκε, ώστε η ειδοποίηση να δείχνει τη δική της ημερομηνία.
    public void statusChanged(Application application, Interview interview) {
        ApplicationStatus status = application.getStatus();
        if (TO_CANDIDATE.contains(status)) {
            User candidate = application.getCandidate();
            if (!candidate.isDeleted()) {
                aboutApplication(candidate, NotificationType.APPLICATION_STATUS, application, interview);
            }
        } else if (TO_COMPANY.contains(status)) {
            for (User recruiter : recruitersOf(application.getCompany())) {
                aboutApplication(recruiter, NotificationType.APPLICATION_STATUS, application, null);
            }
        }
    }

    // Η αίτηση έκλεισε μόνη της, γιατί καλύφθηκαν οι θέσεις: ο υποψήφιος το μαθαίνει έτσι, όχι ως απλή απόρριψη.
    public void closedBecauseFilled(Application application) {
        User candidate = application.getCandidate();
        if (!candidate.isDeleted()) {
            aboutApplication(candidate, NotificationType.POSTING_FILLED, application, null);
        }
    }

    public void postingFilled(JobPosting posting) {
        for (User recruiter : recruitersOf(posting.getCompany())) {
            events.publishEvent(new Pending(recruiter.getId(), NotificationType.POSTING_FILLED, posting.getId(),
                    null, null, null));
        }
    }

    private void aboutApplication(User user, NotificationType type, Application application, Interview interview) {
        // Η κατάσταση κρατιέται τώρα: ως το commit μπορεί να αλλάξει ξανά (π.χ. αποδοχή και μετά κάλυψη).
        events.publishEvent(new Pending(user.getId(), type, application.getPosting().getId(), application.getId(),
                application.getStatus(), interview == null ? null : interview.getId()));
    }

    private List<User> recruitersOf(Company company) {
        return recruiterProfileRepository.findAllByCompanyOrderByIdAsc(company).stream()
                .map(RecruiterProfile::getUser)
                .filter(User::isActive)
                .toList();
    }

    // Χωρίς @Transactional: η δική της συναλλαγή ανοίγει εδώ μέσα, ώστε κάθε λάθος να πιάνεται και να μη φτάνει
    // στον χρήστη μιας ενέργειας που έχει ήδη γίνει commit.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void write(Pending pending) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            tx.executeWithoutResult(status -> {
                User user = entityManager.getReference(User.class, pending.userId());
                Notification notification = pending.applicationId() == null
                        ? Notification.aboutPosting(user, pending.type(),
                                entityManager.getReference(JobPosting.class, pending.postingId()))
                        : Notification.aboutApplication(user, pending.type(),
                                entityManager.find(Application.class, pending.applicationId()), pending.status(),
                                pending.interviewId() == null ? null
                                        : entityManager.getReference(Interview.class, pending.interviewId()));
                notificationRepository.save(notification);
                // Φεύγει στον browser μετά το commit αυτής της συναλλαγής (ChatEvents).
                events.publishEvent(new ChatEvents.NotificationEvent(pending.userId(), ChatEvents.NOTIFICATION,
                        mapper.mapToNotificationReadOnlyDTO(notification)));
            });
        } catch (RuntimeException e) {
            log.warn("Notification not written. Type={}, user={}, posting={}, message={}",
                    pending.type(), pending.userId(), pending.postingId(), e.getMessage());
        }
    }
}
