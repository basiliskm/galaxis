package gr.aueb.cf.galaxis.model;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

// Οι υπηρεσίες με τις οποίες μπαίνει κανείς χωρίς κωδικό (λίστα IDENTITY_PROVIDER, V27).
// Το registrationId του Spring Security είναι το όνομα με πεζά: google, github.
public enum IdentityProvider {
    GOOGLE,
    GITHUB;

    public String registrationId() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<IdentityProvider> ofRegistrationId(String registrationId) {
        return Arrays.stream(values()).filter(provider -> provider.registrationId().equals(registrationId)).findFirst();
    }
}
