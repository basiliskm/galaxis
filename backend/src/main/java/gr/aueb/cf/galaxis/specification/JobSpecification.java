package gr.aueb.cf.galaxis.specification;

import gr.aueb.cf.galaxis.core.filters.JobFilters;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.CompanySector;
import gr.aueb.cf.galaxis.model.EmploymentType;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.JobPostingTechnology;
import gr.aueb.cf.galaxis.model.JobPostingStatus;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.WorkMode;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.UUID;

public final class JobSpecification {
    private static final Specification<JobPosting> ANY = (root, query, cb) -> cb.conjunction();

    private static final Specification<JobPosting> NONE = (root, query, cb) -> cb.disjunction();

    private JobSpecification() {
    }

    public static Specification<JobPosting> build(JobFilters filters, User viewer, Company viewerCompany) {
        return Specification.allOf(
                visibleTo(viewer, viewerCompany),
                textContains(filters.q()),
                inCategory(filters.categoryId()),
                usesAnyTechnology(filters.technologyId()),
                ofCompany(filters.companyId()),
                inSector(filters.sectorId()),
                hasWorkMode(filters.workMode()),
                hasEmploymentType(filters.employmentType()),
                hasExperienceLevel(filters.experienceLevel()),
                inCity(filters.cityId()),
                Boolean.TRUE.equals(filters.withSalary()) ? withSalary() : ANY,
                hasStatus(filters.status()),
                Boolean.TRUE.equals(filters.mine()) ? mine(viewer, viewerCompany) : ANY
        );
    }

    public static Specification<JobPosting> visibleTo(User viewer, Company viewerCompany) {
        if (viewer.hasRole(Role.ADMIN)) {
            return ANY;
        }
        Specification<JobPosting> open = hasStatus(JobPostingStatus.OPEN);
        return viewer.hasRole(Role.RECRUITER)
                ? open.or(companyIs(viewerCompany))
                : open.or(appliedBy(viewer));
    }

    public static Specification<JobPosting> hasUuid(UUID uuid) {
        return (root, query, cb) -> cb.equal(root.get("uuid"), uuid);
    }

    public static Specification<JobPosting> mine(User viewer, Company viewerCompany) {
        if (viewer.hasRole(Role.RECRUITER)) {
            return companyIs(viewerCompany);
        }
        return viewer.hasRole(Role.CANDIDATE) ? appliedBy(viewer) : ANY;
    }

    public static Specification<JobPosting> companyIs(Company company) {
        return company == null ? NONE : (root, query, cb) -> cb.equal(root.get("company"), company);
    }

    public static Specification<JobPosting> appliedBy(User candidate) {
        return (root, query, cb) -> {
            Subquery<Long> applied = query.subquery(Long.class);
            Root<Application> application = applied.from(Application.class);
            applied.select(application.get("id")).where(
                    cb.equal(application.get("posting"), root),
                    cb.equal(application.get("candidate"), candidate));
            return cb.exists(applied);
        };
    }

    public static Specification<JobPosting> textContains(String q) {
        if (q == null || q.isBlank()) return ANY;
        String pattern = "%" + escapeLike(q.strip().toLowerCase()) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), pattern, '\\'),
                cb.like(cb.lower(root.get("description")), pattern, '\\'),
                cb.like(cb.lower(root.get("company").get("name")), pattern, '\\'));
    }

    public static Specification<JobPosting> inCity(Long cityId) {
        return cityId == null ? ANY : (root, query, cb) -> cb.equal(root.get("city").get("id"), cityId);
    }

    // Με μισθό = έχει τουλάχιστον ένα από τα δύο όρια.
    public static Specification<JobPosting> withSalary() {
        return (root, query, cb) -> cb.or(cb.isNotNull(root.get("salaryMin")), cb.isNotNull(root.get("salaryMax")));
    }

    // Αρκεί ένας από τους κλάδους της εταιρείας. Υποερώτημα, για να μη βγαίνει η αγγελία δύο φορές.
    public static Specification<JobPosting> inSector(List<Long> sectorIds) {
        if (sectorIds == null || sectorIds.isEmpty()) return ANY;
        return (root, query, cb) -> {
            Subquery<Long> sector = query.subquery(Long.class);
            Root<CompanySector> row = sector.from(CompanySector.class);
            sector.select(row.get("id")).where(
                    cb.equal(row.get("company"), root.get("company")),
                    row.get("sector").get("id").in(sectorIds));
            return cb.exists(sector);
        };
    }

    public static Specification<JobPosting> inCategory(List<Long> categoryIds) {
        return categoryIds == null || categoryIds.isEmpty() ? ANY
                : (root, query, cb) -> root.get("category").get("id").in(categoryIds);
    }

    // Αρκεί μία από τις τεχνολογίες. Υποερώτημα και όχι join, για να μη βγαίνει η αγγελία δύο φορές.
    public static Specification<JobPosting> usesAnyTechnology(List<Long> technologyIds) {
        if (technologyIds == null || technologyIds.isEmpty()) return ANY;
        return (root, query, cb) -> {
            Subquery<Long> asked = query.subquery(Long.class);
            Root<JobPostingTechnology> row = asked.from(JobPostingTechnology.class);
            asked.select(row.get("id")).where(
                    cb.equal(row.get("posting"), root),
                    row.get("technology").get("id").in(technologyIds));
            return cb.exists(asked);
        };
    }

    public static Specification<JobPosting> ofCompany(List<Long> companyIds) {
        return companyIds == null || companyIds.isEmpty() ? ANY
                : (root, query, cb) -> root.get("company").get("id").in(companyIds);
    }

    public static Specification<JobPosting> hasWorkMode(List<WorkMode> workModes) {
        return workModes == null || workModes.isEmpty() ? ANY : (root, query, cb) -> root.get("workMode").in(workModes);
    }

    public static Specification<JobPosting> hasEmploymentType(List<EmploymentType> types) {
        return types == null || types.isEmpty() ? ANY : (root, query, cb) -> root.get("employmentType").in(types);
    }

    public static Specification<JobPosting> hasExperienceLevel(List<ExperienceLevel> levels) {
        return levels == null || levels.isEmpty() ? ANY : (root, query, cb) -> root.get("experienceLevel").in(levels);
    }

    public static Specification<JobPosting> hasStatus(JobPostingStatus status) {
        return status == null ? ANY : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
