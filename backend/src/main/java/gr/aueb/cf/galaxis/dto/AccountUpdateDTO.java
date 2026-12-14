package gr.aueb.cf.galaxis.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

// Εργασιακή κατάσταση, ειδικότητες, ημερομηνία γέννησης, πόλη, τεχνολογίες και GitHub αφορούν μόνο τον υποψήφιο.
public record AccountUpdateDTO(
        @NotBlank @Size(max = 100)
        String firstname,
        @NotBlank @Size(max = 100)
        String lastname,
        Long employmentStatusId,
        @Size(max = 3)
        List<@NotNull Long> jobCategoryIds,
        @Past
        LocalDate birthDate,
        Long cityId,
        @Size(max = 20)
        List<@NotNull @Valid TechnologySkillInsertDTO> technologies,
        @Size(max = GitHubRule.MAX_LENGTH)
        @Pattern(regexp = GitHubRule.REGEX, message = GitHubRule.MESSAGE)
        String githubUsername
) {
}
