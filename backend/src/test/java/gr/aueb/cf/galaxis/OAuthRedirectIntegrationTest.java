package gr.aueb.cf.galaxis;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Με client id και secret (ψεύτικα) το backend ανοίγει τους δύο πάροχους: το κουμπί στέλνει τον browser
// στο Google / GitHub με το σωστό callback, και μια επιστροφή χωρίς έγκυρο state γυρίζει στην οθόνη με λάθος.
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Import(IdentityFlowIntegrationTest.MailboxConfig.class)
@TestPropertySource(properties = {
        // Base64 του "a-test-key-that-is-at-least-32-bytes-long!"
        "app.security.secret-key=YS10ZXN0LWtleS10aGF0LWlzLWF0LWxlYXN0LTMyLWJ5dGVzLWxvbmch",
        "app.admin.email=",
        "app.admin.password=",
        "app.storage.upload-dir=build/test-uploads",
        "app.frontend-url=http://localhost:4200",
        "app.oauth.google.client-id=google-test-id",
        "app.oauth.google.client-secret=google-test-secret",
        "app.oauth.github.client-id=github-test-id",
        "app.oauth.github.client-secret=github-test-secret"
})
class OAuthRedirectIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    @Autowired private MockMvc mockMvc;

    @Test
    void bothProvidersAreOpen() throws Exception {
        mockMvc.perform(get("/api/auth/providers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("google"))
                .andExpect(jsonPath("$[1]").value("github"));
    }

    @Test
    void theButtonSendsTheBrowserToTheProviderWithOurCallback() throws Exception {
        URI google = URI.create(mockMvc.perform(get("/api/auth/oauth2/authorization/google"))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl());
        assertThat(google.getHost()).isEqualTo("accounts.google.com");
        assertThat(google.getQuery())
                .contains("client_id=google-test-id")
                .contains("redirect_uri=http://localhost/api/auth/oauth2/code/google")
                .contains("scope=openid profile email");

        URI github = URI.create(mockMvc.perform(get("/api/auth/oauth2/authorization/github"))
                .andExpect(status().isFound()).andReturn().getResponse().getRedirectedUrl());
        assertThat(github.getHost()).isEqualTo("github.com");
        assertThat(github.getQuery()).contains("client_id=github-test-id").contains("scope=read:user user:email");
    }

    @Test
    void aReturnWithoutAValidStateGoesBackToTheScreenWithAnError() throws Exception {
        mockMvc.perform(get("/api/auth/oauth2/code/google").param("code", "x").param("state", "forged"))
                .andExpect(status().isFound())
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .isEqualTo("http://localhost:4200/oauth#error=failed&provider=google"));
        mockMvc.perform(get("/api/auth/oauth2/code/unknown").param("code", "x").param("state", "forged"))
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .isEqualTo("http://localhost:4200/oauth#error=failed"));
    }

    @Test
    void theRestOfTheApiStaysBehindTheJwt() throws Exception {
        mockMvc.perform(get("/api/account")).andExpect(status().isUnauthorized());
    }
}
