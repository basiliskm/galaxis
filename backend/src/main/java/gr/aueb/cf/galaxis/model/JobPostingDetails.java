package gr.aueb.cf.galaxis.model;

import java.time.LocalDate;

public record JobPostingDetails(
        String title,
        String description,
        CodeListValue category,
        CodeListValue city,
        WorkMode workMode,
        EmploymentType employmentType,
        ExperienceLevel experienceLevel,
        Integer salaryMin,
        Integer salaryMax,
        int openings,
        LocalDate applicationDeadline
) {
}
