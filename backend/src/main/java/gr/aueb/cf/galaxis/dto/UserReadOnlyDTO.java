package gr.aueb.cf.galaxis.dto;

import java.time.LocalDate;
import java.util.List;

public record UserReadOnlyDTO(
        String uuid,
        String username,
        String email,
        String firstname,
        String lastname,
        String type,
        boolean admin,
        boolean active,
        String employmentStatus,
        List<String> jobCategories,
        LocalDate birthDate,
        String city,
        List<TechnologySkillDTO> technologies,
        UserCompanyDTO company,
        String avatar,
        // Το βιογραφικό του λογαριασμού (μόνο υποψήφιοι)· κενά όταν δεν υπάρχει.
        String cvFileName,
        Long cvSizeBytes,
        // Μόνο υποψήφιοι· ο σύνδεσμος είναι https://github.com/<githubUsername>.
        String githubUsername,
        // false: λογαριασμός από Google / GitHub χωρίς κωδικό· ο πρώτος ορίζεται χωρίς τον τωρινό.
        boolean hasPassword,
        // Email για νέες αιτήσεις, αλλαγές κατάστασης και νέα μηνύματα (V34).
        boolean emailNotifications
) {
}
