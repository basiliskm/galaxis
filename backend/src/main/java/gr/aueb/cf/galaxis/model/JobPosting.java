package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.model.converter.EmploymentTypeConverter;
import gr.aueb.cf.galaxis.model.converter.ExperienceLevelConverter;
import gr.aueb.cf.galaxis.model.converter.JobPostingStatusConverter;
import gr.aueb.cf.galaxis.model.converter.WorkModeConverter;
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
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "job_postings")
public class JobPosting extends AbstractEntity {
    private static final String CODE = "JobPosting";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, columnDefinition = "BINARY(16)")
    private UUID uuid = UUID.randomUUID();

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private CodeListValue category;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false, updatable = false)
    private User author;

    // Κενή μόνο σε αγγελία εξ αποστάσεως.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "city_id")
    private CodeListValue city;

    @Convert(converter = WorkModeConverter.class)
    @Column(name = "work_mode_id", nullable = false)
    private WorkMode workMode;

    @Convert(converter = EmploymentTypeConverter.class)
    @Column(name = "employment_type_id", nullable = false)
    private EmploymentType employmentType;

    // Κενό μόνο σε αγγελίες πριν το V25· κάθε νέα αγγελία και κάθε αλλαγή το ζητά.
    @Convert(converter = ExperienceLevelConverter.class)
    @Column(name = "experience_level_id")
    private ExperienceLevel experienceLevel;

    @Column(name = "salary_min")
    private Integer salaryMin;

    @Column(name = "salary_max")
    private Integer salaryMax;

    @Column(nullable = false)
    private int openings;

    @Column(name = "application_deadline")
    private LocalDate applicationDeadline;

    @Convert(converter = JobPostingStatusConverter.class)
    @Column(name = "status_id", nullable = false)
    private JobPostingStatus status;

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "posting", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private Set<JobPostingTechnology> technologies = new HashSet<>();

    public static final int MAX_TECHNOLOGIES = 10;

    // δημιουργία

    public static JobPosting create(RecruiterProfile recruiter, JobPostingDetails details)
            throws EntityNotAuthorizedException, EntityInvalidArgumentException {
        if (recruiter == null || !recruiter.getUser().hasRole(Role.RECRUITER)) {
            throw new EntityNotAuthorizedException(CODE, "Only recruiters can create job postings");
        }
        JobPosting posting = new JobPosting();
        posting.company = recruiter.getCompany();
        posting.author = recruiter.getUser();
        posting.status = JobPostingStatus.DRAFT;
        posting.applyDetails(details);
        return posting;
    }

    // ενέργειες της εταιρείας

    public void update(RecruiterProfile actor, JobPostingDetails details, long hired, long openOffers)
            throws EntityNotAuthorizedException, EntityInvalidStateException, EntityInvalidArgumentException {
        requireCompanyMember(actor);
        if (status == JobPostingStatus.FILLED || status == JobPostingStatus.CLOSED) {
            throw new EntityInvalidStateException(CODE, "A " + status + " job posting cannot be changed");
        }
        long taken = hired + openOffers;
        if (details != null && details.openings() < taken) {
            throw new EntityInvalidArgumentException(CODE,
                    taken + " places are already taken by hires and open offers; the posting needs at least that many openings");
        }
        applyDetails(details);
        refreshAvailability(hired);
    }

    public void publish(RecruiterProfile actor, LocalDate today)
            throws EntityNotAuthorizedException, EntityInvalidStateException, EntityInvalidArgumentException {
        requireCompanyMember(actor);
        if (status != JobPostingStatus.DRAFT) {
            throw new EntityInvalidStateException(CODE, "Only a draft job posting can be published (status: " + status + ")");
        }
        if (isPastDeadline(today)) {
            throw new EntityInvalidArgumentException(CODE, "The application deadline has already passed");
        }
        status = JobPostingStatus.OPEN;
    }

    public void close(User actor, RecruiterProfile actorProfile)
            throws EntityNotAuthorizedException, EntityInvalidStateException {
        boolean admin = actor != null && actor.hasRole(Role.ADMIN);
        if (!admin && !isManagedBy(actorProfile)) {
            throw new EntityNotAuthorizedException(CODE,
                    "Only the company's recruiters or an administrator can close this job posting");
        }
        if (status != JobPostingStatus.OPEN) {
            throw new EntityInvalidStateException(CODE, "Only an open job posting can be closed (status: " + status + ")");
        }
        status = JobPostingStatus.CLOSED;
    }

    public void ensureCanBeDeleted(RecruiterProfile actor)
            throws EntityNotAuthorizedException, EntityInvalidStateException {
        requireCompanyMember(actor);
        if (status != JobPostingStatus.DRAFT) {
            throw new EntityInvalidStateException(CODE, "Only a draft job posting can be deleted; close it instead");
        }
    }

    // από το service, όταν αλλάζουν αιτήσεις

    public boolean refreshAvailability(long hired) {
        if (status == JobPostingStatus.OPEN && hired >= openings) {
            status = JobPostingStatus.FILLED;
            return true;
        }
        return false;
    }

    // Το service την καλεί μετά το create ή το update, που έχουν ήδη ελέγξει ποιος και πότε αλλάζει.
    public void changeTechnologies(List<TechnologySkill> skills) throws EntityInvalidArgumentException {
        Map<CodeListValue, Integer> wanted = new LinkedHashMap<>();
        for (TechnologySkill skill : skills) {
            if (skill.technology() == null || !skill.technology().belongsTo(CodeLists.TECHNOLOGY)) {
                throw new EntityInvalidArgumentException(CODE, "Not a technology");
            }
            wanted.put(skill.technology(), skill.level());
        }
        if (wanted.size() > MAX_TECHNOLOGIES) {
            throw new EntityInvalidArgumentException(CODE,
                    "A job posting asks for at most " + MAX_TECHNOLOGIES + " technologies");
        }
        technologies.removeIf(existing -> !wanted.containsKey(existing.getTechnology()));
        Map<CodeListValue, JobPostingTechnology> kept = new HashMap<>();
        technologies.forEach(existing -> kept.put(existing.getTechnology(), existing));
        wanted.forEach((technology, minLevel) -> {
            JobPostingTechnology existing = kept.get(technology);
            if (existing == null) {
                technologies.add(new JobPostingTechnology(this, technology, minLevel));
            } else if (!Objects.equals(existing.getMinLevel(), minLevel)) {
                existing.changeMinLevel(minLevel);
            }
        });
    }

    // ερωτήσεις

    public List<JobPostingTechnology> getTechnologies() {
        return technologies.stream()
                .sorted(Comparator.comparingInt((JobPostingTechnology row) -> row.getTechnology().getDisplayOrder())
                        .thenComparing(row -> row.getTechnology().getUcode()))
                .toList();
    }

    public boolean isAcceptingApplications(LocalDate today) {
        return status == JobPostingStatus.OPEN && !isPastDeadline(today);
    }

    public boolean isManagedBy(RecruiterProfile recruiter) {
        return recruiter != null && belongsTo(recruiter.getCompany());
    }

    public boolean belongsTo(Company other) {
        return company != null && company.equals(other);
    }

    // βοηθητικά

    private boolean isPastDeadline(LocalDate today) {
        return applicationDeadline != null && today.isAfter(applicationDeadline);
    }

    private void applyDetails(JobPostingDetails details) throws EntityInvalidArgumentException {
        if (details == null) {
            throw new EntityInvalidArgumentException(CODE, "Job posting details are required");
        }
        if (details.title() == null || details.title().isBlank()) {
            throw new EntityInvalidArgumentException(CODE, "Title is required");
        }
        if (details.description() == null || details.description().isBlank()) {
            throw new EntityInvalidArgumentException(CODE, "Description is required");
        }
        if (details.category() == null || !details.category().belongsTo(CodeLists.JOB_CATEGORY)) {
            throw new EntityInvalidArgumentException(CODE, "A category is required");
        }
        if (details.workMode() == null || details.employmentType() == null || details.experienceLevel() == null) {
            throw new EntityInvalidArgumentException(CODE, "Work mode, employment type and experience level are required");
        }
        if (details.city() != null && !details.city().belongsTo(CodeLists.CITY)) {
            throw new EntityInvalidArgumentException(CODE, "The city must be a value of the list CITY");
        }
        // Στο γραφείο ή υβριδικά, ο υποψήφιος πρέπει να ξέρει πού· εξ αποστάσεως η πόλη είναι προαιρετική.
        if (details.city() == null && details.workMode() != WorkMode.REMOTE) {
            throw new EntityInvalidArgumentException(CODE, "A city is required unless the job is remote");
        }
        if (details.openings() < 1) {
            throw new EntityInvalidArgumentException(CODE, "A job posting needs at least one opening");
        }
        if (isNegative(details.salaryMin()) || isNegative(details.salaryMax())) {
            throw new EntityInvalidArgumentException(CODE, "A salary cannot be negative");
        }
        if (details.salaryMin() != null && details.salaryMax() != null && details.salaryMin() > details.salaryMax()) {
            throw new EntityInvalidArgumentException(CODE, "The minimum salary cannot be higher than the maximum");
        }
        this.title = details.title().strip();
        this.description = details.description().strip();
        this.category = details.category();
        this.city = details.city();
        this.workMode = details.workMode();
        this.employmentType = details.employmentType();
        this.experienceLevel = details.experienceLevel();
        this.salaryMin = details.salaryMin();
        this.salaryMax = details.salaryMax();
        this.openings = details.openings();
        this.applicationDeadline = details.applicationDeadline();
    }

    private static boolean isNegative(Integer amount) {
        return amount != null && amount < 0;
    }

    private void requireCompanyMember(RecruiterProfile actor) throws EntityNotAuthorizedException {
        if (!isManagedBy(actor)) {
            throw new EntityNotAuthorizedException(CODE, "Only recruiters of the company can change this job posting");
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof JobPosting other)) return false;
        return Objects.equals(uuid, other.getUuid());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(uuid);
    }
}
