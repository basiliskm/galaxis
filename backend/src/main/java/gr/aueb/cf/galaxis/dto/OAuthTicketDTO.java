package gr.aueb.cf.galaxis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// employer: ο χρήστης πάτησε το κουμπί από την εγγραφή εργοδότη, οπότε πάει στη φόρμα της εταιρείας.
public record OAuthTicketDTO(@NotBlank @Size(max = 100) String ticket,
                             Boolean employer,
                             @Pattern(regexp = MailLanguage.REGEX, message = MailLanguage.MESSAGE) String language) {
}
