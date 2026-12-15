package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.model.IdentityProvider;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OAuthPiecesTest {

    private static DefaultOidcUser google(boolean verified) {
        Instant now = Instant.now();
        OidcIdToken token = new OidcIdToken("id-token", now, now.plusSeconds(60), Map.of("sub", "1234",
                "email", "Ada@Gmail.com", "email_verified", verified, "given_name", "Ada", "family_name", "Lovelace"));
        return new DefaultOidcUser(AuthorityUtils.NO_AUTHORITIES, token);
    }

    @Test
    void googleGivesTheSubjectTheNamesAndTheEmailOnlyWhenItIsVerified() {
        assertThat(ProviderProfile.of(IdentityProvider.GOOGLE, google(true)))
                .isEqualTo(new ProviderProfile(IdentityProvider.GOOGLE, "1234", "ada@gmail.com", "Ada", "Lovelace", null, null));
        assertThat(ProviderProfile.of(IdentityProvider.GOOGLE, google(false)).email()).isNull();
    }

    @Test
    void gitHubSplitsTheNameAndFallsBackToTheLogin() {
        Map<String, Object> attributes = new HashMap<>(Map.of("id", 42, "login", "octocat", "name", "Mona Lisa Octocat",
                ProviderProfile.GITHUB_VERIFIED_EMAIL, "mona@github.com"));
        assertThat(ProviderProfile.of(IdentityProvider.GITHUB,
                new DefaultOAuth2User(AuthorityUtils.NO_AUTHORITIES, attributes, "id")))
                .isEqualTo(new ProviderProfile(IdentityProvider.GITHUB, "42", "mona@github.com", "Mona Lisa", "Octocat", "octocat", null));

        attributes.remove("name");
        attributes.remove(ProviderProfile.GITHUB_VERIFIED_EMAIL);
        assertThat(ProviderProfile.of(IdentityProvider.GITHUB,
                new DefaultOAuth2User(AuthorityUtils.NO_AUTHORITIES, attributes, "id")))
                .isEqualTo(new ProviderProfile(IdentityProvider.GITHUB, "42", null, "octocat", null, "octocat", null));

        // Ό,τι δεν είναι username του GitHub δεν προτείνεται στη φόρμα.
        attributes.put("login", "-not-a-login-");
        assertThat(ProviderProfile.of(IdentityProvider.GITHUB,
                new DefaultOAuth2User(AuthorityUtils.NO_AUTHORITIES, attributes, "id")).githubUsername()).isNull();
    }

    @Test
    void gitHubKeepsThePrimaryVerifiedEmailElseAnyVerifiedOne() {
        assertThat(GitHubUserService.pick(List.of(
                Map.of("email", "old@x.com", "verified", true, "primary", false),
                Map.of("email", "main@x.com", "verified", true, "primary", true)))).isEqualTo("main@x.com");
        assertThat(GitHubUserService.pick(List.of(
                Map.of("email", "main@x.com", "verified", false, "primary", true),
                Map.of("email", "old@x.com", "verified", true, "primary", false)))).isEqualTo("old@x.com");
        assertThat(GitHubUserService.pick(List.of(Map.of("email", "main@x.com", "verified", false, "primary", true))))
                .isNull();
        assertThat(GitHubUserService.pick(null)).isNull();
    }

    static class MovingClock extends Clock {
        Instant now = Instant.parse("2026-12-14T10:00:00Z");

        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void aTicketWorksOnceAndOnlyBeforeItExpires() {
        MovingClock clock = new MovingClock();
        OAuthTickets tickets = new OAuthTickets(clock);

        String once = tickets.issueLogin(7, IdentityProvider.GOOGLE);
        assertThat(tickets.take(once)).get().isInstanceOf(OAuthTickets.Login.class);
        assertThat(tickets.take(once)).isEmpty();

        String late = tickets.issueLogin(7, IdentityProvider.GOOGLE);
        clock.now = clock.now.plus(OAuthTickets.LOGIN_VALID_FOR);
        assertThat(tickets.take(late)).isEmpty();
        assertThat(tickets.take(null)).isEmpty();
    }

    @Test
    void aSignupTicketStaysForRetriesAndTurnsIntoALoginAfterTheSignup() {
        MovingClock clock = new MovingClock();
        OAuthTickets tickets = new OAuthTickets(clock);
        ProviderProfile profile = new ProviderProfile(IdentityProvider.GITHUB, "42", "mona@github.com", "Mona", null, "mona", null);

        String token = tickets.issueSignup(profile);
        assertThat(tickets.signup(token)).get().extracting(OAuthTickets.Signup::profile).isEqualTo(profile);
        assertThat(tickets.signup(token)).isPresent();

        tickets.signedUp(token, 9, IdentityProvider.GITHUB);
        assertThat(tickets.signup(token)).isEmpty();
        assertThat(tickets.take(token)).get().isEqualTo(new OAuthTickets.Login(9, IdentityProvider.GITHUB,
                clock.now.plus(OAuthTickets.LOGIN_VALID_FOR)));

        String stale = tickets.issueSignup(profile);
        clock.now = clock.now.plus(OAuthTickets.SIGNUP_VALID_FOR).plus(Duration.ofSeconds(1));
        assertThat(tickets.signup(stale)).isEmpty();
    }
}
