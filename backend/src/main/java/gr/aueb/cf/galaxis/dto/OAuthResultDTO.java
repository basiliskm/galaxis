package gr.aueb.cf.galaxis.dto;

/** Ένα από τα δύο είναι γεμάτο: login (γνωστός χρήστης) ή signup (νέος). */
public record OAuthResultDTO(AuthenticationResponseDTO login, OAuthSignupDTO signup) {
}
