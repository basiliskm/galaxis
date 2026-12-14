package gr.aueb.cf.galaxis;

import com.jayway.jsonpath.JsonPath;
import gr.aueb.cf.galaxis.authentication.OAuthLoginService;
import gr.aueb.cf.galaxis.authentication.ProviderProfile;
import gr.aueb.cf.galaxis.model.IdentityProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Σύνδεση με Google / GitHub (docs/02 §23). Ο γύρος στον ίδιο τον πάροχο δεν τρέχει εδώ: το test ξεκινά
// από αυτό που θα έφερνε η επιστροφή του, ένα ProviderProfile, και περνά από τα πραγματικά endpoints.
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Import(IdentityFlowIntegrationTest.MailboxConfig.class)
@TestPropertySource(properties = {
        // Base64 του "a-test-key-that-is-at-least-32-bytes-long!"
        "app.security.secret-key=YS10ZXN0LWtleS10aGF0LWlzLWF0LWxlYXN0LTMyLWJ5dGVzLWxvbmch",
        "app.security.jwt-expiration=600000",
        "app.admin.email=",
        "app.admin.password=",
        "app.storage.upload-dir=build/test-uploads",
        // Χωρίς κλειδιά, όποιο κι αν είναι το .env του υπολογιστή (το διαβάζει και το test).
        "app.oauth.google.client-id=",
        "app.oauth.google.client-secret=",
        "app.oauth.github.client-id=",
        "app.oauth.github.client-secret="
})
class OAuthLoginIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private OAuthLoginService oauth;

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private long valueId(String ucode) {
        return jdbc.queryForObject("SELECT id FROM code_list_values WHERE ucode = ?", Long.class, ucode);
    }

    private ResultActions exchange(String ticket) throws Exception {
        return mockMvc.perform(post("/api/auth/oauth/ticket").contentType(MediaType.APPLICATION_JSON)
                .content("{\"ticket\": \"%s\"}".formatted(ticket)));
    }

    private ResultActions register(String username, String email, String password, String verificationToken,
                                   String identityToken) throws Exception {
        String body = """
                {"username": "%s", "email": "%s", "password": %s, "confirmPassword": %s, "firstname": "Ada",
                 "lastname": "Lovelace", "employmentStatusId": %d, "jobCategoryIds": [%d], "birthDate": "1990-05-01",
                 "cityId": %d, "technologies": [{"technologyId": %d, "level": 6}],
                 "verificationToken": %s, "identityToken": %s, "language": "en"}
                """.formatted(username, email, json(password), json(password), valueId("EMP_FULL_TIME"),
                valueId("CAT_BACKEND"), valueId("CITY_ATHENS"), valueId("TECH_JAVA"), json(verificationToken),
                json(identityToken));
        return mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String json(String text) {
        return text == null ? "null" : "\"" + text + "\"";
    }

    private int identities(String subject) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM user_identities WHERE subject = ?", Integer.class, subject);
    }

    @Test
    void withoutClientIdsNoProviderIsOpen() throws Exception {
        mockMvc.perform(get("/api/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aNewEmailSignsUpWithoutAnEmailCodeOrAPasswordAndIsLoggedInRightAfter() throws Exception {
        String username = unique("ada");
        String email = username + "@gmail.com";
        String subject = "google-" + username;
        String ticket = oauth.resolve(new ProviderProfile(IdentityProvider.GOOGLE, subject, email, "Ada", "Lovelace", null))
                .orElseThrow();

        String signup = exchange(ticket).andExpect(status().isOk())
                .andExpect(jsonPath("$.login").doesNotExist())
                .andExpect(jsonPath("$.signup.provider").value("google"))
                .andExpect(jsonPath("$.signup.email").value(email))
                .andExpect(jsonPath("$.signup.firstname").value("Ada"))
                .andExpect(jsonPath("$.signup.githubUsername").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String identityToken = JsonPath.read(signup, "$.signup.identityToken");
        // Το εισιτήριο του URL δεν ξαναπιάνει.
        exchange(ticket).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OAUTH_TICKET_INVALID"));

        // Άλλο email από αυτό του παρόχου: όχι.
        register(username, "other_" + email, null, null, identityToken)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OAUTH_TICKET_INVALID"));
        register(username, email, null, null, identityToken)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value(username.toLowerCase()));
        assertThat(identities(subject)).isOne();

        // Το ίδιο εισιτήριο φέρνει τώρα το login, μία φορά.
        exchange(identityToken).andExpect(status().isOk())
                .andExpect(jsonPath("$.signup").doesNotExist())
                .andExpect(jsonPath("$.login.token").isNotEmpty())
                .andExpect(jsonPath("$.login.user.email").value(email));
        exchange(identityToken).andExpect(status().isBadRequest());

        // Από εδώ και πέρα ο ίδιος λογαριασμός Google μπαίνει κατευθείαν.
        String again = oauth.resolve(new ProviderProfile(IdentityProvider.GOOGLE, subject, email, "Ada", "Lovelace", null))
                .orElseThrow();
        exchange(again).andExpect(status().isOk()).andExpect(jsonPath("$.login.user.username").value(username.toLowerCase()));
        assertThat(jdbc.queryForObject("SELECT last_login IS NOT NULL FROM user_identities WHERE subject = ?",
                Boolean.class, subject)).isTrue();
    }

    @Test
    void aVerifiedEmailThatIsAlreadyRegisteredLinksTheAccountOnItsOwn() throws Exception {
        String subject = "github-" + unique("basil");
        String ticket = oauth.resolve(new ProviderProfile(IdentityProvider.GITHUB, subject, "basiliskm@example.com",
                "Basil", null, "basiliskm")).orElseThrow();

        exchange(ticket).andExpect(status().isOk())
                .andExpect(jsonPath("$.login.user.username").value("basiliskm"));
        assertThat(jdbc.queryForObject("""
                SELECT c.username FROM user_identities i JOIN user_credentials c ON c.user_id = i.user_id
                JOIN code_list_values p ON p.id = i.provider_id WHERE i.subject = ? AND p.ucode = 'IDP_GITHUB'""",
                String.class, subject)).isEqualTo("basiliskm");
    }

    @Test
    void aSignupThroughGitHubSuggestsItsUsernameForTheGitHubField() throws Exception {
        String username = unique("mona");
        String ticket = oauth.resolve(new ProviderProfile(IdentityProvider.GITHUB, "github-" + username,
                username + "@github.com", "Mona", null, "mona-" + username)).orElseThrow();
        exchange(ticket).andExpect(status().isOk())
                .andExpect(jsonPath("$.signup.provider").value("github"))
                .andExpect(jsonPath("$.signup.githubUsername").value("mona-" + username));
    }

    @Test
    void withoutAVerifiedEmailNobodyIsLoggedIn() {
        assertThat(oauth.resolve(new ProviderProfile(IdentityProvider.GITHUB, unique("gh"), null, "No", "Email", null)))
                .isEmpty();
    }

    @Test
    void aSignupNeedsExactlyOneProofAndAPasswordWithoutAProvider() throws Exception {
        String username = unique("bob");
        register(username, username + "@example.com", null, "some-token", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.passwordGiven").exists());
        register(username, username + "@example.com", "Secret#123", null, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.emailProven").exists());
        register(username, username + "@example.com", "Secret#123", "some-token", "other-token")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.emailProven").exists());
        exchange("no-such-ticket").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OAUTH_TICKET_INVALID"));
    }
}
