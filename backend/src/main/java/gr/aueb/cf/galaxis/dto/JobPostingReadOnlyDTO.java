package gr.aueb.cf.galaxis.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record JobPostingReadOnlyDTO(
        String uuid,
        String title,
        String description,
        Long companyId,
        String companyName,
        String companyLogo,
        Long categoryId,
        String categoryName,
        String categoryNameEl,
        Long cityId,
        String cityName,
        String cityNameEl,
        String workMode,
        String employmentType,
        String experienceLevel,
        Integer salaryMin,
        Integer salaryMax,
        int openings,
        LocalDate applicationDeadline,
        String status,
        boolean acceptingApplications,
        boolean managedByYou,
        UserSummaryDTO createdBy,
        Instant createdAt,
        List<TechnologySkillDTO> technologies,
        ApplicationRefDTO myApplication
) {
    public JobPostingReadOnlyDTO withMyApplication(ApplicationRefDTO application) {
        return new JobPostingReadOnlyDTO(uuid, title, description, companyId, companyName, companyLogo, categoryId,
                categoryName, categoryNameEl, cityId, cityName, cityNameEl, workMode, employmentType, experienceLevel, salaryMin, salaryMax, openings, applicationDeadline, status,
                acceptingApplications, managedByYou, createdBy, createdAt, technologies, application);
    }
}
