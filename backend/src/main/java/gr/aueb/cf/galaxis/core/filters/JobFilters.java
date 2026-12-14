package gr.aueb.cf.galaxis.core.filters;

import gr.aueb.cf.galaxis.model.EmploymentType;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import gr.aueb.cf.galaxis.model.JobPostingStatus;
import gr.aueb.cf.galaxis.model.WorkMode;

import java.util.List;

// Μέσα σε κάθε λίστα αρκεί μία τιμή (ή)· ανάμεσα στα φίλτρα πρέπει να ισχύουν όλα (και).
public record JobFilters(
        String q,
        List<Long> categoryId,
        List<Long> technologyId,
        List<Long> companyId,
        List<Long> sectorId,
        List<WorkMode> workMode,
        List<EmploymentType> employmentType,
        List<ExperienceLevel> experienceLevel,
        Long cityId,
        Boolean withSalary,
        JobPostingStatus status,
        Boolean mine
) {
}
