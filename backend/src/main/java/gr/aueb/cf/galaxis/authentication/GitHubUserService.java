package gr.aueb.cf.galaxis.authentication;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Το GitHub δεν είναι OpenID Connect: το /user δίνει το email μόνο αν ο χρήστης το έχει δημόσιο, και
// χωρίς να λέει αν είναι επιβεβαιωμένο. Το /user/emails (scope user:email) τα λέει όλα· κρατάμε το
// κύριο αν είναι επιβεβαιωμένο, αλλιώς το πρώτο επιβεβαιωμένο.
@Component
public class GitHubUserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {
    static final String EMAILS_URL = "https://api.github.com/user/emails";

    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> users = new DefaultOAuth2UserService();
    private final RestClient github = RestClient.create();

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        OAuth2User user = users.loadUser(request);
        Map<String, Object> attributes = new HashMap<>(user.getAttributes());
        String email = verifiedEmail(request.getAccessToken().getTokenValue());
        if (email != null) {
            attributes.put(ProviderProfile.GITHUB_VERIFIED_EMAIL, email);
        }
        return new DefaultOAuth2User(user.getAuthorities(), attributes, "id");
    }

    private String verifiedEmail(String accessToken) {
        try {
            List<Map<String, Object>> emails = github.get().uri(EMAILS_URL)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .header("Accept", "application/vnd.github+json")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() { });
            return pick(emails);
        } catch (RestClientException e) {
            return null;
        }
    }

    static String pick(List<Map<String, Object>> emails) {
        if (emails == null) {
            return null;
        }
        return emails.stream()
                .filter(email -> Boolean.TRUE.equals(email.get("verified")) && email.get("email") instanceof String)
                .min(Comparator.comparing(email -> !Boolean.TRUE.equals(email.get("primary"))))
                .map(email -> (String) email.get("email"))
                .orElse(null);
    }
}
