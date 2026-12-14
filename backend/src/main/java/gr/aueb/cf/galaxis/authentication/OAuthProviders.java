package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.model.IdentityProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

// Ποιοι πάροχοι είναι ανοιχτοί: όσοι έχουν client id ΚΑΙ secret στο .env (GOOGLE_*, GITHUB_*).
// Χωρίς κανέναν, το backend ξεκινά κανονικά και η οθόνη δεν δείχνει κουμπιά — έτσι τρέχουν και τα tests.
@Component
public class OAuthProviders {
    // Όλα κάτω από το /api, όπως τα υπόλοιπα του backend.
    public static final String AUTHORIZATION_BASE = "/api/auth/oauth2/authorization";
    public static final String CALLBACK_BASE = "/api/auth/oauth2/code";

    private final List<ClientRegistration> registrations = new ArrayList<>();

    public OAuthProviders(@Value("${app.oauth.google.client-id:}") String googleId,
                          @Value("${app.oauth.google.client-secret:}") String googleSecret,
                          @Value("${app.oauth.github.client-id:}") String githubId,
                          @Value("${app.oauth.github.client-secret:}") String githubSecret) {
        if (configured(googleId, googleSecret)) {
            registrations.add(CommonOAuth2Provider.GOOGLE.getBuilder(IdentityProvider.GOOGLE.registrationId())
                    .clientId(googleId).clientSecret(googleSecret)
                    .redirectUri("{baseUrl}" + CALLBACK_BASE + "/{registrationId}")
                    .build());
        }
        if (configured(githubId, githubSecret)) {
            registrations.add(CommonOAuth2Provider.GITHUB.getBuilder(IdentityProvider.GITHUB.registrationId())
                    .clientId(githubId).clientSecret(githubSecret)
                    .redirectUri("{baseUrl}" + CALLBACK_BASE + "/{registrationId}")
                    .scope("read:user", "user:email")
                    .build());
        }
    }

    public List<ClientRegistration> registrations() {
        return List.copyOf(registrations);
    }

    public List<String> enabled() {
        return registrations.stream().map(ClientRegistration::getRegistrationId).toList();
    }

    private static boolean configured(String id, String secret) {
        return id != null && !id.isBlank() && secret != null && !secret.isBlank();
    }
}
