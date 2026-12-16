package gr.aueb.cf.galaxis;

import com.jayway.jsonpath.JsonPath;
import gr.aueb.cf.galaxis.IdentityFlowIntegrationTest.Mail;
import gr.aueb.cf.galaxis.IdentityFlowIntegrationTest.RecordingMailSender;
import gr.aueb.cf.galaxis.authentication.StandingUsers;
import gr.aueb.cf.galaxis.core.StandingJobs;
import gr.aueb.cf.galaxis.service.ChatEvents;
import gr.aueb.cf.galaxis.service.EmailNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Email για αιτήσεις, καταστάσεις και μηνύματα (V34, docs/02 §30). Η αναμονή είναι 0 εδώ, και η εργασία καλείται
// με το χέρι (run): ό,τι «πέρασαν τα 5 λεπτά» γίνεται στην κλήση. Κάθε test σε δική του εταιρεία.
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
        "app.mail.notify-delay=PT0S"
})
class EmailNotifierIntegrationTest {
    private static final String AUTH = "Authorization";
    private static final String STEF = "stef@example.com";
    private static final String BASILISKM = "basiliskm@example.com";

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StandingJobs standingJobs;
    @Autowired private EmailNotifier emailNotifier;
    @Autowired private ChatEvents chatEvents;
    @Autowired private RecordingMailSender mailbox;

    private String stef;
    private String basiliskm;

    @BeforeEach
    void logIn() throws Exception {
        standingJobs.run(null);
        stef = bearer("stef");
        basiliskm = bearer("basiliskm");
        preferences(stef, "en", true);
        preferences(basiliskm, "en", true);
        // ό,τι άφησε ένα άλλο test κρίνεται τώρα, και τα inbox αδειάζουν
        emailNotifier.run();
        for (String address : List.of(STEF, BASILISKM, "comethealth.hr@example.com", "pulsar.hr@example.com",
                "nebula.hr@example.com")) {
            drain(address);
        }
    }

    @Test
    void whatCameTogetherLeavesInOneEmailOnlyIfStillUnread() throws Exception {
        String recruiter = bearer("comethealth");
        preferences(recruiter, "en", true);
        String posting = postingOf("Comet Health");
        String stefApplication = apply(stef, posting);
        String basiliskmApplication = apply(basiliskm, posting);

        emailNotifier.run();
        Mail mail = mailbox.next("comethealth.hr@example.com", Duration.ofSeconds(5));
        assertThat(mail).isNotNull();
        assertThat(mail.subject()).isEqualTo("GalAxis: 2 updates for you");
        assertThat(mail.text()).contains("Stef GalAxis applied for", "Basiliskm GalAxis applied for");
        assertThat(mail.html()).contains("/notifications", "/account", "Stop these emails");
        assertThat(mail.logo()).isTrue();
        assertThat(nothingFor("comethealth.hr@example.com")).isTrue();

        // Κάθε γεγονός κρίνεται μία φορά.
        emailNotifier.run();
        assertThat(nothingFor("comethealth.hr@example.com")).isTrue();

        // Ο υποψήφιος που το διάβασε στην ώρα του δεν παίρνει email· όποιος δεν το διάβασε, παίρνει.
        act(recruiter, stefApplication, "screen").andExpect(status().isOk());
        act(recruiter, basiliskmApplication, "screen").andExpect(status().isOk());
        mockMvc.perform(post("/api/notifications/read").header(AUTH, stef)).andExpect(status().isNoContent());
        emailNotifier.run();
        assertThat(nothingFor(STEF)).isTrue();
        Mail screened = mailbox.next(BASILISKM, Duration.ofSeconds(5));
        assertThat(screened.subject()).startsWith("GalAxis: Comet Health is reviewing your application for «");
    }

    @Test
    void nothingWhileInTheAppOrWithTheSwitchOffAndTheLanguageOfTheUser() throws Exception {
        String recruiter = bearer("pulsar");
        preferences(recruiter, "en", true);
        long recruiterId = userId("pulsar");
        String posting = postingOf("Pulsar Games");

        // Με ανοιχτή καρτέλα: τίποτα, ούτε όταν φύγει αργότερα.
        chatEvents.subscribe(recruiterId);
        String application = apply(stef, posting);
        emailNotifier.run();
        chatEvents.disconnect(recruiterId);
        emailNotifier.run();
        assertThat(nothingFor("pulsar.hr@example.com")).isTrue();

        // Με κλειστό διακόπτη: τίποτα.
        preferences(stef, "el", false).andExpect(jsonPath("$.emailNotifications").value(false));
        act(recruiter, application, "screen").andExpect(status().isOk());
        emailNotifier.run();
        assertThat(nothingFor(STEF)).isTrue();

        // Ανοιχτός ξανά, στα ελληνικά. Η απόσυρση πάει στην εταιρεία, στα αγγλικά της.
        preferences(stef, null, true).andExpect(jsonPath("$.emailNotifications").value(true));
        preferences(recruiter, "el", null);
        act(stef, application, "withdraw").andExpect(status().isOk());
        emailNotifier.run();
        Mail withdrawn = mailbox.next("pulsar.hr@example.com", Duration.ofSeconds(5));
        assertThat(withdrawn.subject()).startsWith("GalAxis: Ο/Η Stef GalAxis απέσυρε την αίτηση για «");
        assertThat(withdrawn.html()).contains("lang=\"el\"", "Σταμάτα αυτά τα email");

        mockMvc.perform(put("/api/account/preferences").header(AUTH, stef).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"language\": \"fr\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void oneEmailPerConversationAndTheNextOnlyAfterItIsRead() throws Exception {
        String recruiter = bearer("nebula");
        String application = apply(stef, postingOf("Nebula Labs"));
        String conversation = JsonPath.read(mockMvc.perform(post("/api/conversations").header(AUTH, recruiter)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"applicationUuid\": \"%s\"}".formatted(application)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.uuid");

        send(recruiter, conversation, "Hello Stef!");
        send(recruiter, conversation, "Are you free on Monday?");
        emailNotifier.run();
        Mail mail = mailbox.next(STEF, Duration.ofSeconds(5));
        assertThat(mail.subject()).startsWith("2 new messages from ");
        assertThat(mail.text()).contains("Hello Stef!", "Are you free on Monday?");
        assertThat(mail.html()).contains("/messages/" + conversation);
        assertThat(nothingFor(STEF)).isTrue();

        // Δεν τη διάβασε ακόμη: κανένα δεύτερο email.
        send(recruiter, conversation, "Ping");
        emailNotifier.run();
        assertThat(nothingFor(STEF)).isTrue();

        // Τη διάβασε· το επόμενο μήνυμα φέρνει νέο email, μόνο με τα νέα.
        mockMvc.perform(post("/api/conversations/" + conversation + "/read").header(AUTH, stef))
                .andExpect(status().isNoContent());
        send(recruiter, conversation, "One more thing");
        emailNotifier.run();
        Mail next = mailbox.next(STEF, Duration.ofSeconds(5));
        assertThat(next.subject()).startsWith("New message from ");
        assertThat(next.text()).contains("One more thing").doesNotContain("Hello Stef!");

        // Σε σίγαση: τίποτα.
        mockMvc.perform(post("/api/conversations/" + conversation + "/read").header(AUTH, stef));
        mockMvc.perform(put("/api/conversations/" + conversation + "/mute").header(AUTH, stef)
                .contentType(MediaType.APPLICATION_JSON).content("{\"muted\": true}")).andExpect(status().isOk());
        send(recruiter, conversation, "Muted");
        emailNotifier.run();
        assertThat(nothingFor(STEF)).isTrue();
    }

    // βοηθητικά

    private boolean nothingFor(String address) throws InterruptedException {
        return mailbox.next(address, Duration.ofMillis(200)) == null;
    }

    private void drain(String address) throws InterruptedException {
        while (mailbox.next(address, Duration.ZERO) != null) {
            // άδειασμα
        }
    }

    private ResultActions preferences(String token, String language, Boolean emailNotifications) throws Exception {
        String body = "{\"language\": %s, \"emailNotifications\": %s}".formatted(
                language == null ? "null" : "\"" + language + "\"", emailNotifications);
        return mockMvc.perform(put("/api/account/preferences").header(AUTH, token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private void send(String token, String conversation, String body) throws Exception {
        mockMvc.perform(multipart("/api/conversations/" + conversation + "/messages").param("body", body)
                        .header(AUTH, token))
                .andExpect(status().isCreated());
    }

    private ResultActions act(String token, String application, String action) throws Exception {
        return mockMvc.perform(post("/api/applications/" + application + "/" + action).header(AUTH, token));
    }

    private long userId(String username) {
        return jdbc.queryForObject("SELECT user_id FROM user_credentials WHERE username = ?", Long.class, username);
    }

    private String postingOf(String company) {
        return jdbc.queryForObject("""
                SELECT BIN_TO_UUID(p.uuid) FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE c.name = ? ORDER BY p.id LIMIT 1""", String.class, company);
    }

    private String apply(String token, String posting) throws Exception {
        String body = mockMvc.perform(multipart("/api/jobs/" + posting + "/applications")
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf",
                                "%PDF-1.7\nemails\n%%EOF".getBytes(StandardCharsets.US_ASCII)))
                        .header(AUTH, token))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.uuid");
    }

    private String bearer(String username) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, StandingUsers.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(body, "$.token");
    }
}
