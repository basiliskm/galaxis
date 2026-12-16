package gr.aueb.cf.galaxis.dto;

import jakarta.validation.constraints.Pattern;

// Οι προτιμήσεις του λογαριασμού (V34). Ό,τι λείπει μένει όπως είναι.
// language: η γλώσσα των email· την στέλνει η οθόνη μόνη της όταν αλλάζει ή όταν συνδέεται ο χρήστης.
public record AccountPreferencesDTO(
        @Pattern(regexp = MailLanguage.REGEX, message = MailLanguage.MESSAGE)
        String language,
        Boolean emailNotifications
) {
}
