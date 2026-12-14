package gr.aueb.cf.galaxis.dto;

import gr.aueb.cf.galaxis.model.EmploymentType;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import gr.aueb.cf.galaxis.model.WorkMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public record JobPostingInsertDTO(

        @NotBlank @Size(max = 200)
        String title,

        @NotBlank @Size(max = 10_000)
        String description,

        @NotNull
        Long categoryId,

        // Υποχρεωτική εκτός αν η αγγελία είναι εξ αποστάσεως (ο έλεγχος στο JobPosting).
        Long cityId,

        @NotNull
        WorkMode workMode,

        @NotNull
        EmploymentType employmentType,

        @NotNull
        ExperienceLevel experienceLevel,

        @PositiveOrZero
        Integer salaryMin,

        @PositiveOrZero
        Integer salaryMax,

        @Min(1) @Max(100)
        int openings,

        LocalDate applicationDeadline,
        @Size(max = 10)
        List<@NotNull @Valid TechnologySkillInsertDTO> technologies
) {
}
