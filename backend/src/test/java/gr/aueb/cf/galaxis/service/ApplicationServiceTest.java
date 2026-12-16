package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ApplicationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.InterviewInsertDTO;
import gr.aueb.cf.galaxis.dto.JobStatsDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.ApplicationStatusChange;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.EmploymentType;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.JobPostingDetails;
import gr.aueb.cf.galaxis.model.JobPostingStatus;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.WorkMode;
import gr.aueb.cf.galaxis.repository.ApplicationRepository;
import gr.aueb.cf.galaxis.repository.ApplicationRepository.StatusCount;
import gr.aueb.cf.galaxis.repository.JobPostingRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApplicationServiceTest {
    private static final CodeListValue ATHENS = new CodeListValue(CodeLists.CITY, "CITY_ATHENS", "Athens", 10);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneId.of("Europe/Athens"));
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);
    private static final Instant NOW = CLOCK.instant();
    private static final StoredFile CV = new StoredFile("cv.pdf", "application/pdf", 1_000, "2026/12/a.pdf");
    private static final MockMultipartFile UPLOAD =
            new MockMultipartFile("cv", "cv.pdf", "application/pdf", "%PDF-1.7".getBytes());

    @Mock private ApplicationRepository applicationRepository;
    @Mock private JobPostingRepository postingRepository;
    @Mock private RecruiterProfileRepository recruiterProfileRepository;
    @Mock private IFileStorageService storage;
    @Mock private UserRepository userRepository;
    @Mock private Notifier notifier;
    @Spy private Mapper mapper;

    private ApplicationService service;

    private final Company acme = new Company("Acme", null, null);
    private final CodeListValue backend = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_BACKEND", "Backend", 10);
    private final RecruiterProfile anna = new RecruiterProfile(
            new User("anna", "anna@acme.example", "x", "Anna", "R", Role.RECRUITER), acme, false);
    private final RecruiterProfile george = new RecruiterProfile(
            new User("george", "george@globex.example", "x", "George", "R", Role.RECRUITER), new Company("Globex", null, null), false);
    private final User maria = new User("maria", "maria@example.com", "x", "Maria", "P", Role.CANDIDATE);
    private final User eleni = new User("eleni", "eleni@example.com", "x", "Eleni", "M", Role.CANDIDATE);
    private final User admin = new User("admin", "admin@galaxis.local", "x", "System", "Administrator", Role.ADMIN);

    @BeforeEach
    void setUp() {
        service = new ApplicationService(applicationRepository, postingRepository, recruiterProfileRepository,
                userRepository, storage, notifier, mapper, CLOCK);
    }

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private JobPosting posting(int openings, LocalDate deadline, LocalDate publishedOn) throws Exception {
        JobPosting posting = JobPosting.create(anna, new JobPostingDetails("Java developer", "Spring Boot", backend,
                ATHENS, WorkMode.HYBRID, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, openings, deadline));
        posting.publish(anna, publishedOn);
        return posting;
    }

    private JobPosting open(int openings) throws Exception {
        return posting(openings, null, TODAY);
    }

    private Application inInterview(User candidate, JobPosting posting) throws Exception {
        Application application = Application.apply(candidate, posting, CV, null, TODAY);
        application.scheduleInterview(anna, NOW.plus(Duration.ofDays(2)), "Room 1", null, NOW);
        return application;
    }

    private Application offered(User candidate, JobPosting posting) throws Exception {
        Application application = inInterview(candidate, posting);
        application.makeOffer(anna, 0, 0, null);
        return application;
    }

    private void visible(JobPosting posting) {
        when(postingRepository.findOne(ArgumentMatchers.<Specification<JobPosting>>any()))
                .thenReturn(Optional.of(posting));
    }

    private void recruiter(RecruiterProfile profile) {
        when(recruiterProfileRepository.findByUser(profile.getUser())).thenReturn(Optional.of(profile));
    }

    private void found(Application application) {
        when(applicationRepository.findByUuid(application.getUuid())).thenReturn(Optional.of(application));
    }

    private static StatusCount count(ApplicationStatus status, long total) {
        return new StatusCount() {
            @Override public ApplicationStatus getStatus() { return status; }
            @Override public long getTotal() { return total; }
        };
    }

    // αίτηση

    @Test
    void anApplicationStoresTheCvAndStartsAsSubmitted() throws Exception {
        JobPosting posting = open(1);
        visible(posting);
        when(storage.storeCv(UPLOAD)).thenReturn(CV);

        ApplicationReadOnlyDTO result = service.apply(posting.getUuid(), UPLOAD, "  Hello  ", maria);

        assertThat(result.status()).isEqualTo("SUBMITTED");
        assertThat(result.coverLetter()).isEqualTo("Hello");
        assertThat(result.cvFileName()).isEqualTo("cv.pdf");
        assertThat(result.availableActions()).containsExactly("WITHDRAW");
        assertThat(result.history()).singleElement().satisfies(change -> {
            assertThat(change.fromStatus()).isNull();
            assertThat(change.toStatus()).isEqualTo("SUBMITTED");
        });
        verify(applicationRepository).save(any(Application.class));
        verify(notifier).applicationSubmitted(any(Application.class));
    }

    @Test
    void aSecondApplicationIs409AndNoFileIsWritten() throws Exception {
        JobPosting posting = open(1);
        visible(posting);
        when(applicationRepository.existsByPostingAndCandidate(posting, maria)).thenReturn(true);

        assertThatThrownBy(() -> service.apply(posting.getUuid(), UPLOAD, null, maria))
                .isInstanceOf(EntityAlreadyExistsException.class);
        verify(storage, never()).storeCv(any());
    }

    @Test
    void withoutAFileTheApplicationGetsItsOwnCopyOfTheAccountCv() throws Exception {
        JobPosting posting = open(1);
        visible(posting);
        StoredFile accountCv = new StoredFile("maria-cv.pdf", "application/pdf", 2_000, "2026/11/account.pdf");
        maria.changeCv(accountCv);
        when(userRepository.findByUuid(maria.getUuid())).thenReturn(Optional.of(maria));
        when(storage.copyCv(accountCv))
                .thenReturn(new StoredFile("maria-cv.pdf", "application/pdf", 2_000, "2026/12/copy.pdf"));

        ApplicationReadOnlyDTO result = service.apply(posting.getUuid(), null, null, maria);

        assertThat(result.cvFileName()).isEqualTo("maria-cv.pdf");
        verify(storage, never()).storeCv(any());
        verify(applicationRepository).save(org.mockito.ArgumentMatchers.<Application>argThat(
                application -> application.getCv().storagePath().equals("2026/12/copy.pdf")));
    }

    @Test
    void withoutAFileAndWithoutAnAccountCvTheApplicationIs400() throws Exception {
        JobPosting posting = open(1);
        visible(posting);
        when(userRepository.findByUuid(maria.getUuid())).thenReturn(Optional.of(maria));

        assertThatThrownBy(() -> service.apply(posting.getUuid(), null, null, maria))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("A CV is required");
        verify(applicationRepository, never()).save(any());
    }

    @Test
    void twoApplicationsAtTheSameTimeEndAs409NotAsADatabaseError() throws Exception {
        JobPosting posting = open(1);
        visible(posting);
        when(storage.storeCv(UPLOAD)).thenReturn(CV);
        when(applicationRepository.save(any(Application.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for uk_applications_posting_candidate"));

        assertThatThrownBy(() -> service.apply(posting.getUuid(), UPLOAD, null, maria))
                .isInstanceOf(EntityAlreadyExistsException.class);
    }

    @Test
    void aPostingYouCannotSeeIs404() throws Exception {
        when(postingRepository.findOne(ArgumentMatchers.<Specification<JobPosting>>any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.apply(java.util.UUID.randomUUID(), UPLOAD, null, maria))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void theCvIsDeletedWhenTheApplicationIsNotCommitted() throws Exception {
        // Η προθεσμία ήταν χθες: ο κανόνας αποτυγχάνει ΑΦΟΥ γραφτεί το αρχείο.
        JobPosting expired = posting(1, TODAY.minusDays(1), TODAY.minusDays(1));
        visible(expired);
        when(storage.storeCv(UPLOAD)).thenReturn(CV);
        TransactionSynchronizationManager.initSynchronization();

        assertThatThrownBy(() -> service.apply(expired.getUuid(), UPLOAD, null, maria))
                .isInstanceOf(EntityInvalidStateException.class);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(storage).delete(CV.storagePath());
    }

    @Test
    void aCommittedApplicationKeepsItsCv() throws Exception {
        JobPosting posting = open(1);
        visible(posting);
        when(storage.storeCv(UPLOAD)).thenReturn(CV);
        TransactionSynchronizationManager.initSynchronization();

        service.apply(posting.getUuid(), UPLOAD, null, maria);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));

        verify(storage, never()).delete(any());
    }

    // ποιος βλέπει

    @Test
    void theCandidateAndTheCompanySeeTheApplicationWithTheirOwnButtons() throws Exception {
        Application application = inInterview(maria, open(1));
        when(applicationRepository.findDetailedByUuid(application.getUuid())).thenReturn(Optional.of(application));
        recruiter(anna);

        assertThat(service.getApplication(application.getUuid(), maria).availableActions())
                .containsExactly("WITHDRAW");
        assertThat(service.getApplication(application.getUuid(), anna.getUser()).availableActions())
                .containsExactly("SCHEDULE_INTERVIEW", "MAKE_OFFER", "REJECT");
    }

    @Test
    void anotherCandidateAnotherCompanyAndTheAdminGet404() throws Exception {
        Application application = inInterview(maria, open(1));
        when(applicationRepository.findDetailedByUuid(application.getUuid())).thenReturn(Optional.of(application));
        recruiter(george);

        for (User outsider : List.of(eleni, george.getUser(), admin)) {
            assertThatThrownBy(() -> service.getApplication(application.getUuid(), outsider))
                    .as(outsider.getEmail())
                    .isInstanceOf(EntityNotFoundException.class);
        }
    }

    @Test
    void theCvOfSomeoneElsesApplicationIs404AndNeverReadFromDisk() throws Exception {
        Application application = inInterview(maria, open(1));
        found(application);

        assertThatThrownBy(() -> service.getCv(application.getUuid(), eleni))
                .isInstanceOf(EntityNotFoundException.class);
        verify(storage, never()).load(any());
    }

    @Test
    void anotherCompanysRecruiterCannotActOnTheApplication() throws Exception {
        Application application = inInterview(maria, open(1));
        found(application);
        recruiter(george);

        assertThatThrownBy(() -> service.reject(application.getUuid(), "No", george.getUser()))
                .isInstanceOf(EntityNotFoundException.class);
        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.INTERVIEW);
    }

    @Test
    void anotherCompanysPostingApplicationsAre403() throws Exception {
        JobPosting posting = open(1);
        recruiter(george);
        when(postingRepository.findByUuid(posting.getUuid())).thenReturn(Optional.of(posting));

        assertThatThrownBy(() -> service.getPostingApplications(posting.getUuid(), null, null, george.getUser()))
                .isInstanceOf(EntityNotAuthorizedException.class);
    }

    // θέσεις

    @Test
    void anOfferCountsTheOpeningsOnlyAfterLockingThePosting() throws Exception {
        JobPosting posting = open(1);
        Application application = inInterview(maria, posting);
        found(application);
        recruiter(anna);
        when(postingRepository.findLockedById(any())).thenReturn(Optional.of(posting));

        ApplicationReadOnlyDTO result = service.makeOffer(application.getUuid(), "Welcome", anna.getUser());

        assertThat(result.status()).isEqualTo("OFFERED");
        InOrder order = inOrder(postingRepository, applicationRepository);
        order.verify(postingRepository).findLockedById(any());
        order.verify(applicationRepository).countByPostingAndStatus(posting, ApplicationStatus.HIRED);
        order.verify(applicationRepository).countByPostingAndStatus(posting, ApplicationStatus.OFFERED);
    }

    @Test
    void noOfferWhenEveryOpeningHasAnOpenOffer() throws Exception {
        JobPosting posting = open(1);
        Application application = inInterview(maria, posting);
        found(application);
        recruiter(anna);
        when(postingRepository.findLockedById(any())).thenReturn(Optional.of(posting));
        when(applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.HIRED)).thenReturn(0L);
        when(applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.OFFERED)).thenReturn(1L);

        assertThatThrownBy(() -> service.makeOffer(application.getUuid(), null, anna.getUser()))
                .isInstanceOf(EntityInvalidStateException.class)
                .hasMessageContaining("opening");
    }

    @Test
    void acceptingTheLastOpeningFillsThePostingAndRejectsTheOthers() throws Exception {
        JobPosting posting = open(1);
        Application maria1 = offered(maria, posting);
        Application eleni1 = Application.apply(eleni, posting, CV, null, TODAY);
        found(maria1);
        when(postingRepository.findLockedById(any())).thenReturn(Optional.of(posting));
        when(applicationRepository.findAllByPostingAndStatusIn(posting, ApplicationStatus.ACTIVE))
                .thenReturn(List.of(eleni1));

        ApplicationReadOnlyDTO result = service.acceptOffer(maria1.getUuid(), null, maria);

        assertThat(result.status()).isEqualTo("HIRED");
        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.FILLED);
        assertThat(eleni1.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        ApplicationStatusChange last = eleni1.getStatusChanges().getLast();
        assertThat(last.getChangedBy()).isNull();
        assertThat(last.getComment()).isNull();
        // η εταιρεία μαθαίνει την αποδοχή και ότι καλύφθηκε· η Ελένη ότι η θέση καλύφθηκε
        InOrder order = inOrder(notifier);
        order.verify(notifier).statusChanged(maria1, null);
        order.verify(notifier).closedBecauseFilled(eleni1);
        order.verify(notifier).postingFilled(posting);
    }

    @Test
    void acceptingWithOpeningsLeftKeepsThePostingOpen() throws Exception {
        JobPosting posting = open(2);
        Application application = offered(maria, posting);
        found(application);
        when(postingRepository.findLockedById(any())).thenReturn(Optional.of(posting));

        service.acceptOffer(application.getUuid(), null, maria);

        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.OPEN);
        verify(applicationRepository, never()).findAllByPostingAndStatusIn(any(), any());
        verify(notifier).statusChanged(application, null);
        verify(notifier, never()).postingFilled(any());
    }

    @Test
    void onlyTheCandidateAcceptsTheirOffer() throws Exception {
        Application application = offered(maria, open(1));
        found(application);

        assertThatThrownBy(() -> service.acceptOffer(application.getUuid(), null, eleni))
                .isInstanceOf(EntityNotFoundException.class);
        verify(postingRepository, never()).findLockedById(any());
    }

    @Test
    void anInterviewInThePastIsRejectedWithTheServerClock() throws Exception {
        Application application = Application.apply(maria, open(1), CV, null, TODAY);
        found(application);
        recruiter(anna);

        InterviewInsertDTO yesterday = new InterviewInsertDTO(NOW.minus(Duration.ofDays(1)), "Room 1", null);
        assertThatThrownBy(() -> service.scheduleInterview(application.getUuid(), yesterday, anna.getUser()))
                .isInstanceOf(EntityInvalidArgumentException.class);
    }

    @Test
    void interviewRoundsAreNumbered() throws Exception {
        Application application = inInterview(maria, open(1));
        found(application);
        recruiter(anna);

        ApplicationReadOnlyDTO result = service.scheduleInterview(application.getUuid(),
                new InterviewInsertDTO(NOW.plus(Duration.ofDays(7)), " https://meet.example/abc ", " "), anna.getUser());

        assertThat(result.interviews()).hasSize(2);
        assertThat(result.interviews().getLast().roundNumber()).isEqualTo(2);
        assertThat(result.interviews().getLast().location()).isEqualTo("https://meet.example/abc");
        assertThat(result.interviews().getLast().notes()).isNull();
        // η ειδοποίηση δείχνει τη νέα συνέντευξη, που γράφεται πρώτα
        InOrder order = inOrder(applicationRepository, notifier);
        order.verify(applicationRepository).flush();
        order.verify(notifier).statusChanged(org.mockito.ArgumentMatchers.eq(application),
                org.mockito.ArgumentMatchers.argThat(interview -> interview.getRoundNumber() == 2));
    }

    // στατιστικά

    @Test
    void statsListEveryStageAndTheFreeOpenings() throws Exception {
        JobPosting posting = open(3);
        recruiter(anna);
        when(postingRepository.findByUuid(posting.getUuid())).thenReturn(Optional.of(posting));
        when(applicationRepository.countByStatus(posting)).thenReturn(List.of(
                count(ApplicationStatus.SUBMITTED, 4), count(ApplicationStatus.HIRED, 1),
                count(ApplicationStatus.OFFERED, 1)));

        JobStatsDTO stats = service.getStats(posting.getUuid(), anna.getUser());

        assertThat(stats.totalApplications()).isEqualTo(6);
        assertThat(stats.hired()).isEqualTo(1);
        assertThat(stats.openOffers()).isEqualTo(1);
        assertThat(stats.remainingOpenings()).isEqualTo(1);
        assertThat(stats.applicationsByStatus()).hasSize(ApplicationStatus.values().length)
                .containsEntry("SUBMITTED", 4L)
                .containsEntry("REJECTED", 0L);
        assertThat(stats.applicationsByStatus().keySet()).first().isEqualTo("SUBMITTED");
    }
}
