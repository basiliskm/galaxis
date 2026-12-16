package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.TestMySql;
import gr.aueb.cf.galaxis.core.ClockConfig;
import gr.aueb.cf.galaxis.core.JpaAuditingConfig;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.EmploymentType;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.JobPostingDetails;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.WorkMode;
import gr.aueb.cf.galaxis.repository.ApplicationRepository;
import gr.aueb.cf.galaxis.repository.CodeListValueRepository;
import gr.aueb.cf.galaxis.repository.CompanyRepository;
import gr.aueb.cf.galaxis.repository.JobPostingRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({ ApplicationService.class, Notifier.class, Mapper.class, ClockConfig.class, JpaAuditingConfig.class })
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers(disabledWithoutDocker = true)
class ConcurrentOfferTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    private static final StoredFile CV = new StoredFile("cv.pdf", "application/pdf", 1_000, "2026/12/cv.pdf");

    @Autowired private IApplicationService applicationService;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private CodeListValueRepository codeListValueRepository;
    @Autowired private CompanyRepository companyRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RecruiterProfileRepository recruiterProfileRepository;
    @Autowired private JobPostingRepository postingRepository;
    @Autowired private ApplicationRepository applicationRepository;

    @MockitoBean private IFileStorageService fileStorageService;

    private TransactionTemplate tx;
    private User anna;
    private User nikos;
    private JobPosting posting;
    private Application maria;
    private Application eleni;

    private interface Work { void run() throws Exception; }

    private void inTransaction(Work work) {
        tx.executeWithoutResult(status -> {
            try {
                work.run();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        String run = UUID.randomUUID().toString().substring(0, 8);

        inTransaction(() -> {
            CodeListValue backend = codeListValueRepository.findAllByListCodeAndActiveTrue(CodeLists.JOB_CATEGORY, Sort.by("id")).getFirst();
            Company acme = companyRepository.save(new Company("Acme " + run, null, null));
            anna = userRepository.save(new User("anna-" + run, "anna-" + run + "@acme.example", "x", "Anna", "R", Role.RECRUITER));
            nikos = userRepository.save(new User("nikos-" + run, "nikos-" + run + "@acme.example", "x", "Nikos", "K", Role.RECRUITER));
            RecruiterProfile annaProfile = recruiterProfileRepository.save(new RecruiterProfile(anna, acme, false));
            recruiterProfileRepository.save(new RecruiterProfile(nikos, acme, false));

            posting = JobPosting.create(annaProfile, new JobPostingDetails("Java developer", "Spring Boot", backend,
                    codeListValueRepository.findByUcode("CITY_ATHENS").orElseThrow(), WorkMode.HYBRID, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, null));
            posting.publish(annaProfile, LocalDate.now());
            postingRepository.save(posting);

            Instant now = Instant.now();
            maria = inInterview(candidate("maria", run), annaProfile, now);
            eleni = inInterview(candidate("eleni", run), annaProfile, now);
        });
    }

    private User candidate(String name, String run) {
        return userRepository.save(new User(name + "-" + run, name + "-" + run + "@example.com", "x", name, "C", Role.CANDIDATE));
    }

    private Application inInterview(User candidate, RecruiterProfile recruiter, Instant now) throws Exception {
        Application application = Application.apply(candidate, posting, CV, null, LocalDate.now());
        application.scheduleInterview(recruiter, now.plus(Duration.ofDays(3)), "Room 1", null, now);
        return applicationRepository.save(application);
    }

    private long offersFor(JobPosting posting) {
        return new TransactionTemplate(transactionManager).execute(status ->
                applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.OFFERED));
    }

    @Test
    void twoOffersForTheLastOpeningAtTheSameTimeLeaveExactlyOne() throws Exception {
        CyclicBarrier bothCounted = new CyclicBarrier(2);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        List<Future<?>> results = new ArrayList<>();
        try {
            for (Object[] offer : List.of(new Object[] { maria, anna }, new Object[] { eleni, nikos })) {
                Application application = (Application) offer[0];
                User recruiter = (User) offer[1];
                results.add(threads.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    try {
                        applicationService.makeOffer(application.getUuid(), null, recruiter);
                        bothCounted.await(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })));
            }

            int succeeded = 0;
            List<Throwable> failures = new ArrayList<>();
            for (Future<?> result : results) {
                try {
                    result.get(30, TimeUnit.SECONDS);
                    succeeded++;
                } catch (ExecutionException e) {
                    failures.add(e.getCause());
                }
            }

            assertThat(succeeded).isEqualTo(1);
            assertThat(failures).singleElement().isInstanceOf(OptimisticLockingFailureException.class);
            assertThat(offersFor(posting)).isEqualTo(1);
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void oneAfterTheOtherTheSecondOfferIsARuleViolation() throws Exception {
        applicationService.makeOffer(maria.getUuid(), null, anna);

        assertThatThrownBy(() -> applicationService.makeOffer(eleni.getUuid(), null, nikos))
                .isInstanceOf(EntityInvalidStateException.class)
                .hasMessageContaining("opening");
        assertThat(offersFor(posting)).isEqualTo(1);
    }

    @Test
    void acceptingTheLastOpeningFillsThePostingAndRejectsTheOtherCandidate() throws Exception {
        applicationService.makeOffer(maria.getUuid(), null, anna);
        applicationService.acceptOffer(maria.getUuid(), "Thank you", maria.getCandidate());

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(postingRepository.findByUuid(posting.getUuid()).orElseThrow().getStatus().name())
                    .isEqualTo("FILLED");
            Application other = applicationRepository.findByUuid(eleni.getUuid()).orElseThrow();
            assertThat(other.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
            assertThat(other.getStatusChanges().getLast().getComment()).isNull();
            assertThat(other.getStatusChanges().getLast().getChangedBy()).isNull();
        });
    }
}
