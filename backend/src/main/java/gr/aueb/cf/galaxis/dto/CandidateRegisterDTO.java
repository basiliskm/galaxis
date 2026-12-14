package gr.aueb.cf.galaxis.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public record CandidateRegisterDTO(

        @NotBlank
        @Pattern(regexp = UsernameRule.REGEX, message = UsernameRule.MESSAGE)
        String username,

        @NotBlank @Email @Size(max = 150)
        String email,

        @Pattern(regexp = PasswordRule.REGEX, message = PasswordRule.MESSAGE)
        String password,

        String confirmPassword,

        @NotBlank @Size(max = 100)
        String firstname,

        @NotBlank @Size(max = 100)
        String lastname,

        @NotNull
        Long employmentStatusId,

        @NotEmpty @Size(max = 3)
        List<@NotNull Long> jobCategoryIds,
        @NotNull @Past
        LocalDate birthDate,
        @NotNull
        Long cityId,
        @NotEmpty @Size(max = 20)
        List<@NotNull @Valid TechnologySkillInsertDTO> technologies,

        @Size(max = GitHubRule.MAX_LENGTH)
        @Pattern(regexp = GitHubRule.REGEX, message = GitHubRule.MESSAGE)
        String githubUsername,

        @Size(max = 100)
        String verificationToken,

        @Size(max = 100)
        String identityToken,

        @Pattern(regexp = MailLanguage.REGEX, message = MailLanguage.MESSAGE)
        String language
) {
    // Η απόδειξη του email: ο κωδικός που στάλθηκε (verificationToken) Ή η σύνδεση με Google / GitHub
    // (identityToken, docs/02 §23). Με τον πάροχο ο κωδικός πρόσβασης είναι προαιρετικός (απόφαση χρήστη).
    @JsonIgnore
    @AssertTrue(message = "give either the verification token of the email or the identity token, not both")
    public boolean isEmailProven() {
        return given(verificationToken) != given(identityToken);
    }

    @JsonIgnore
    @AssertTrue(message = "must not be null")
    public boolean isPasswordGiven() {
        return given(identityToken) || password != null;
    }

    private static boolean given(String token) {
        return token != null && !token.isBlank();
    }

    @JsonIgnore
    @AssertTrue(message = "the two passwords must be the same")
    public boolean isPasswordConfirmed() {
        return Objects.equals(password, confirmPassword);
    }
}
