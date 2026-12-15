package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.dto.GitHubRule;
import gr.aueb.cf.galaxis.model.IdentityProvider;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.util.Map;

/**
 * Ποιος είναι ο χρήστης, όπως τον είπε το Google ή το GitHub.
 *
 * @param email          το email ΜΟΝΟ αν ο πάροχος το έχει επιβεβαιώσει· αλλιώς null, και δεν συνεχίζουμε
 * @param githubUsername το login του GitHub, για το πεδίο GitHub της εγγραφής· null στο Google
 * @param pictureUrl     η φωτογραφία του λογαριασμού στον πάροχο, ή null
 */
public record ProviderProfile(IdentityProvider provider, String subject, String email, String firstname,
                              String lastname, String githubUsername, String pictureUrl) {
    static final int MAX_NAME_LENGTH = 100;

    // Το GitHub δεν δίνει email στο /user όταν είναι ιδιωτικό: το GitHubUserService το φέρνει από το
    // /user/emails και το γράφει εδώ, μόνο αν είναι επιβεβαιωμένο.
    static final String GITHUB_VERIFIED_EMAIL = "galaxis_verified_email";

    public static ProviderProfile of(IdentityProvider provider, OAuth2User user) {
        return switch (provider) {
            case GOOGLE -> google((OidcUser) user);
            case GITHUB -> github(user.getAttributes());
        };
    }

    private static ProviderProfile google(OidcUser user) {
        String email = Boolean.TRUE.equals(user.getEmailVerified()) ? user.getEmail() : null;
        return new ProviderProfile(IdentityProvider.GOOGLE, user.getSubject(), normalized(email),
                cut(user.getGivenName()), cut(user.getFamilyName()), null, text(user.getPicture()));
    }

    private static ProviderProfile github(Map<String, Object> attributes) {
        // Το GitHub έχει ένα ελεύθερο «name»: το τελευταίο κομμάτι γίνεται επώνυμο.
        String name = text(attributes.get("name"));
        String login = text(attributes.get("login"));
        String firstname = login;
        String lastname = null;
        if (name != null) {
            int space = name.lastIndexOf(' ');
            firstname = space > 0 ? name.substring(0, space) : name;
            lastname = space > 0 ? name.substring(space + 1) : null;
        }
        return new ProviderProfile(IdentityProvider.GITHUB, String.valueOf(attributes.get("id")),
                normalized(text(attributes.get(GITHUB_VERIFIED_EMAIL))), cut(firstname), cut(lastname), githubLogin(login),
                text(attributes.get("avatar_url")));
    }

    // Ό,τι δεν μοιάζει με username του GitHub δεν προτείνεται: ο χρήστης το γράφει μόνος του.
    private static String githubLogin(String login) {
        return login != null && login.length() <= GitHubRule.MAX_LENGTH && login.matches(GitHubRule.REGEX) ? login : null;
    }

    private static String text(Object value) {
        return value instanceof String text && !text.isBlank() ? text.strip() : null;
    }

    private static String normalized(String email) {
        return email == null || email.isBlank() ? null : User.normalizeEmail(email);
    }

    private static String cut(String text) {
        return text == null || text.length() <= MAX_NAME_LENGTH ? text : text.substring(0, MAX_NAME_LENGTH);
    }
}
