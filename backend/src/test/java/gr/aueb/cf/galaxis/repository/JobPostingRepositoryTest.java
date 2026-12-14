package gr.aueb.cf.galaxis.repository;

import gr.aueb.cf.galaxis.TestMySql;
import gr.aueb.cf.galaxis.core.JpaAuditingConfig;
import gr.aueb.cf.galaxis.core.filters.JobFilters;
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
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.TechnologySkill;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.WorkMode;
import gr.aueb.cf.galaxis.service.JobPostingService;
import gr.aueb.cf.galaxis.specification.JobSpecification;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import(JpaAuditingConfig.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class JobPostingRepositoryTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    private static final LocalDate TODAY = LocalDate.now();
    private static final StoredFile CV = new StoredFile("cv.pdf", "application/pdf", 1_000, "2026/12/cv.pdf");
    private static final JobFilters NO_FILTERS = new JobFilters(null, null, null, null, null, null, null, null, null, null, null, null);

    @Autowired private TestEntityManager em;
    @Autowired private CodeListValueRepository codeListValueRepository;
    @Autowired private JobPostingRepository postingRepository;
    @Autowired private ApplicationRepository applicationRepository;

    private CodeListValue backend;
    private CodeListValue thessaloniki;
    private Company acme;
    private Company globex;
    private User anna;           // recruiter της Acme
    private RecruiterProfile annaProfile;
    private User george;         // recruiter της Globex
    private User maria;          // υποψήφια, με αίτηση στη Globex
    private User eleni;          // υποψήφια, χωρίς αιτήσεις
    private User admin;
    private JobPosting javaJob;

    private CodeListValue category(String name) {
        return codeListValueRepository.findAllByListCodeAndActiveTrue(CodeLists.JOB_CATEGORY, Sort.unsorted()).stream()
                .filter(value -> value.getDescription().equals(name)).findFirst().orElseThrow();
    }

    private CodeListValue city(String ucode) {
        return codeListValueRepository.findByUcode(ucode).orElseThrow();
    }

    @BeforeEach
    void setUp() throws Exception {
        backend = category("Backend");
        thessaloniki = city("CITY_THESSALONIKI");

        acme = em.persist(new Company("Acme", "Software house", "https://acme.example"));
        globex = em.persist(new Company("Globex", null, null));
        anna = em.persist(new User("anna", "anna@acme.example", "x", "Anna", "R", Role.RECRUITER));
        annaProfile = em.persist(new RecruiterProfile(anna, acme, false));
        george = em.persist(new User("george", "george@globex.example", "x", "George", "R", Role.RECRUITER));
        RecruiterProfile georgeProfile = em.persist(new RecruiterProfile(george, globex, false));
        maria = em.persist(new User("maria", "maria@example.com", "x", "Maria", "P", Role.CANDIDATE));
        eleni = em.persist(new User("eleni", "eleni@example.com", "x", "Eleni", "M", Role.CANDIDATE));
        admin = em.persist(new User("admin", "admin@galaxis.local", "x", "System", "Admin", Role.ADMIN));

        javaJob = JobPosting.create(annaProfile, details("Java developer", "Spring Boot", WorkMode.HYBRID, "CITY_ATHENS"));
        javaJob.publish(annaProfile, TODAY);
        em.persist(javaJob);

        em.persist(JobPosting.create(annaProfile, details("Acme draft", "Not ready", WorkMode.REMOTE, null)));

        JobPosting globexJob = JobPosting.create(georgeProfile, details("Globex data engineer", "Kafka", WorkMode.ON_SITE, "CITY_THESSALONIKI"));
        globexJob.publish(georgeProfile, TODAY);
        em.persist(globexJob);
        em.persist(Application.apply(maria, globexJob, CV, null, TODAY));
        globexJob.close(george, georgeProfile);

        em.flush();
    }

    private JobPostingDetails details(String title, String description, WorkMode mode, String cityUcode) {
        return new JobPostingDetails(title, description, backend, cityUcode == null ? null : city(cityUcode), mode, EmploymentType.FULL_TIME, ExperienceLevel.MID,
                null, null, 1, null);
    }

    private List<String> titlesVisibleTo(User viewer, JobFilters filters) {
        Company company = viewer.equals(anna) ? acme : viewer.equals(george) ? globex : null;
        return postingRepository.findAll(JobSpecification.build(filters, viewer, company), PageRequest.of(0, 50))
                .map(JobPosting::getTitle).getContent();
    }

    // ορατότητα

    @Test
    void aCandidateSeesOpenPostingsAndTheOnesTheyAppliedTo() {
        assertThat(titlesVisibleTo(maria, NO_FILTERS)).containsExactlyInAnyOrder("Java developer", "Globex data engineer");
        assertThat(titlesVisibleTo(eleni, NO_FILTERS)).containsExactly("Java developer");
    }

    @Test
    void aRecruiterSeesOpenPostingsAndEverythingOfTheirCompany() {
        assertThat(titlesVisibleTo(anna, NO_FILTERS)).containsExactlyInAnyOrder("Java developer", "Acme draft");
        assertThat(titlesVisibleTo(george, NO_FILTERS)).containsExactlyInAnyOrder("Java developer", "Globex data engineer");
    }

    @Test
    void anAdminSeesEverything() {
        assertThat(titlesVisibleTo(admin, NO_FILTERS)).hasSize(3);
    }

    @Test
    void mineMeansMyCompanyForARecruiterAndMyApplicationsForACandidate() {
        JobFilters mine = new JobFilters(null, null, null, null, null, null, null, null, null, null, null, true);

        assertThat(titlesVisibleTo(anna, mine)).containsExactlyInAnyOrder("Java developer", "Acme draft");
        assertThat(titlesVisibleTo(maria, mine)).containsExactly("Globex data engineer");
        assertThat(titlesVisibleTo(eleni, mine)).isEmpty();
    }

    @Test
    void theFiltersNarrowTheVisiblePostings() {
        assertThat(titlesVisibleTo(admin, new JobFilters(null, null, null, null, null, List.of(WorkMode.REMOTE), null, null, null, null, null, null)))
                .containsExactly("Acme draft");
        assertThat(titlesVisibleTo(admin, new JobFilters(null, null, null, List.of(globex.getId()), null, null, null, null, null, null, null, null)))
                .containsExactly("Globex data engineer");
        assertThat(titlesVisibleTo(admin, new JobFilters(null, null, null, null, null, null, null, null, thessaloniki.getId(), null, null, null)))
                .containsExactly("Globex data engineer");
    }

    private static JobFilters level(ExperienceLevel level) {
        return new JobFilters(null, null, null, null, null, null, null, List.of(level), null, null, null, null);
    }

    @Test
    void experienceSalaryAndSectorNarrowTheVisiblePostings() throws Exception {
        JobPosting senior = JobPosting.create(annaProfile, new JobPostingDetails("Senior Java", "Payments", backend, null,
                WorkMode.REMOTE, EmploymentType.FULL_TIME, ExperienceLevel.SENIOR, 50_000, null, 1, null));
        senior.publish(annaProfile, TODAY);
        em.persist(senior);
        acme.changeProfile(new Company.Profile("Acme", null, null, null, null, null, null, null, null,
                List.of(city("SEC_FINTECH")), List.of()));
        em.flush();

        assertThat(titlesVisibleTo(eleni, level(ExperienceLevel.SENIOR))).containsExactly("Senior Java");
        assertThat(titlesVisibleTo(eleni, level(ExperienceLevel.LEAD))).isEmpty();
        assertThat(titlesVisibleTo(eleni, new JobFilters(null, null, null, null, null, null, null, null, null, true, null, null)))
                .containsExactly("Senior Java");
        assertThat(titlesVisibleTo(admin, new JobFilters(null, null, null, null, List.of(city("SEC_FINTECH").getId()), null,
                null, null, null, null, null, null)))
                .containsExactlyInAnyOrder("Java developer", "Acme draft", "Senior Java");
    }

    @Test
    void theDeadlineSortPutsPostingsWithoutADeadlineLast() throws Exception {
        for (int days : new int[] {10, 3}) {
            JobPosting posting = JobPosting.create(annaProfile, new JobPostingDetails("In " + days + " days", "D", backend,
                    null, WorkMode.REMOTE, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, TODAY.plusDays(days)));
            posting.publish(annaProfile, TODAY);
            em.persist(posting);
        }
        em.flush();

        Pageable byDeadline = JobPostingService.sortable(PageRequest.of(0, 50, Sort.by("applicationDeadline")));
        assertThat(postingRepository.findAll(JobSpecification.build(NO_FILTERS, eleni, null), byDeadline)
                .map(JobPosting::getTitle).getContent())
                .containsExactly("In 3 days", "In 10 days", "Java developer");
    }

    @Test
    void theTextSearchIgnoresCaseAndTreatsPercentLiterally() {
        assertThat(titlesVisibleTo(eleni, new JobFilters("SPRING", null, null, null, null, null, null, null, null, null, null, null)))
                .containsExactly("Java developer");
        assertThat(titlesVisibleTo(eleni, new JobFilters("%", null, null, null, null, null, null, null, null, null, null, null))).isEmpty();
    }

    @Test
    void severalCategoriesMeanAnyOfThem() throws Exception {
        CodeListValue frontend = category("Frontend");
        CodeListValue mobile = category("Mobile");
        JobPosting angularJob = JobPosting.create(annaProfile, new JobPostingDetails("Angular developer", "Signals",
                frontend, city("CITY_ATHENS"), WorkMode.REMOTE, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, null));
        angularJob.publish(annaProfile, TODAY);
        em.persist(angularJob);
        em.flush();

        assertThat(titlesVisibleTo(eleni, new JobFilters(null, List.of(backend.getId(), frontend.getId()), null,
                null, null, null, null, null, null, null, null, null)))
                .containsExactlyInAnyOrder("Java developer", "Angular developer");
        assertThat(titlesVisibleTo(eleni, new JobFilters(null, List.of(frontend.getId(), mobile.getId()), null,
                null, null, null, null, null, null, null, null, null)))
                .containsExactly("Angular developer");
        assertThat(titlesVisibleTo(eleni, new JobFilters(null, List.of(), null, null, null, null, null, null, null, null, null, null)))
                .containsExactlyInAnyOrder("Java developer", "Angular developer");
    }

    private CodeListValue technology(String ucode) {
        return codeListValueRepository.findAllByListCodeAndActiveTrue(CodeLists.TECHNOLOGY, Sort.unsorted()).stream()
                .filter(value -> value.getUcode().equals(ucode)).findFirst().orElseThrow();
    }

    @Test
    void theTechnologyFilterKeepsPostingsThatAskForAnyOfThem() throws Exception {
        CodeListValue java = technology("TECH_JAVA");
        CodeListValue kotlin = technology("TECH_KOTLIN");
        CodeListValue vue = technology("TECH_VUE_JS");
        javaJob.changeTechnologies(List.of(new TechnologySkill(java, 6), new TechnologySkill(kotlin, null)));
        em.flush();

        assertThat(titlesVisibleTo(eleni, new JobFilters(null, null, List.of(java.getId(), vue.getId()),
                null, null, null, null, null, null, null, null, null))).containsExactly("Java developer");
        assertThat(titlesVisibleTo(eleni, new JobFilters(null, null, List.of(java.getId(), kotlin.getId()),
                null, null, null, null, null, null, null, null, null))).containsExactly("Java developer");
        assertThat(titlesVisibleTo(eleni, new JobFilters(null, null, List.of(vue.getId()),
                null, null, null, null, null, null, null, null, null))).isEmpty();
    }

    @Test
    void theTechnologiesOfAPostingAreStoredWithTheirLevel() throws Exception {
        javaJob.changeTechnologies(List.of(new TechnologySkill(technology("TECH_JAVA"), 9)));
        em.flush();
        em.clear();

        JobPosting loaded = postingRepository.findByUuid(javaJob.getUuid()).orElseThrow();
        assertThat(loaded.getTechnologies()).singleElement().satisfies(row -> {
            assertThat(row.getTechnology().getUcode()).isEqualTo("TECH_JAVA");
            assertThat(row.getMinLevel()).isEqualTo(9);
        });
    }

    @Test
    void theTextSearchAlsoMatchesTheCompanyName() {
        assertThat(titlesVisibleTo(admin, new JobFilters("ACME", null, null, null, null, null, null, null, null, null, null, null)))
                .containsExactlyInAnyOrder("Java developer", "Acme draft");
    }

    @Test
    void thePostingCanBeLoadedWithAForcedVersionIncrement() {
        em.clear();

        JobPosting locked = postingRepository.findLockedByUuid(javaJob.getUuid()).orElseThrow();

        assertThat(locked.getCategory().getDescription()).isEqualTo("Backend");
        assertThat(locked.getCompany().getName()).isEqualTo("Acme");
    }

    // αιτήσεις

    @Test
    void theDatabaseAllowsOneApplicationPerPostingAndCandidate() throws Exception {
        em.persist(Application.apply(eleni, javaJob, CV, null, TODAY));
        em.flush();

        Application second = Application.apply(eleni, javaJob, CV, "Second try", TODAY);
        assertThatThrownBy(() -> {
            em.persist(second);
            em.flush();
        }).isInstanceOf(PersistenceException.class);
    }

    @Test
    void anApplicationKeepsItsHistoryAndInterviews() throws Exception {
        Application application = Application.apply(eleni, javaJob, CV, "Hello", TODAY);
        application.screen(annaProfile, null);
        Instant now = Instant.now();
        application.scheduleInterview(annaProfile, now.plus(Duration.ofDays(3)), "Room 2", "Bring a laptop", now);
        em.persist(application);
        em.flush();
        em.clear();

        Application reloaded = applicationRepository.findByUuid(application.getUuid()).orElseThrow();
        assertThat(reloaded.getStatusChanges()).extracting(ApplicationStatusChange::getToStatus)
                .containsExactly(ApplicationStatus.SUBMITTED, ApplicationStatus.SCREENING, ApplicationStatus.INTERVIEW);
        assertThat(reloaded.getInterviews()).hasSize(1);
        assertThat(reloaded.getInterviews().getFirst().getLocation()).isEqualTo("Room 2");
        assertThat(reloaded.getCv().storagePath()).isEqualTo("2026/12/cv.pdf");
        assertThat(applicationRepository.countByPostingAndStatus(javaJob, ApplicationStatus.INTERVIEW)).isEqualTo(1);
    }
}
