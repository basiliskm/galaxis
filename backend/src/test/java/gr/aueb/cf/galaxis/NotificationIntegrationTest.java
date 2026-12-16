package gr.aueb.cf.galaxis;

import com.jayway.jsonpath.JsonPath;
import gr.aueb.cf.galaxis.authentication.StandingUsers;
import gr.aueb.cf.galaxis.core.StandingJobs;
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
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Κέντρο ειδοποιήσεων (V33), πάνω στις εταιρείες του demo. Κάθε test παίζει σε δική του εταιρεία.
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
        "app.storage.upload-dir=build/test-uploads"
})
class NotificationIntegrationTest {
    private static final String AUTH = "Authorization";

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StandingJobs standingJobs;

    private String stef;
    private String basiliskm;

    @BeforeEach
    void logIn() throws Exception {
        standingJobs.run(null);
        stef = bearer("stef");
        basiliskm = bearer("basiliskm");
    }

    @Test
    void theCompanyHearsOfApplicationsAndAnswersAndTheCandidateOfEveryStep() throws Exception {
        String recruiter = bearer("comethealth");
        String posting = postingOf("Comet Health");
        jdbc.update("UPDATE job_postings SET openings = 1 WHERE uuid = UUID_TO_BIN(?)", posting);
        String stefApplication = apply(stef, posting);
        String basiliskmApplication = apply(basiliskm, posting);

        // Νέες αιτήσεις: η νεότερη πρώτη, με το όνομα του υποψηφίου.
        notifications(recruiter, false)
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].type").value("NEW_APPLICATION"))
                .andExpect(jsonPath("$.content[0].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.content[0].applicationUuid").value(basiliskmApplication))
                .andExpect(jsonPath("$.content[0].postingUuid").value(posting))
                .andExpect(jsonPath("$.content[0].candidate.fullName").value("Basiliskm GalAxis"))
                .andExpect(jsonPath("$.content[0].company.name").value("Comet Health"))
                .andExpect(jsonPath("$.content[0].read").value(false))
                .andExpect(jsonPath("$.content[1].applicationUuid").value(stefApplication));
        assertThat(unread(recruiter)).isEqualTo(2);
        assertThat(unread(stef)).isZero();

        // Ο υποψήφιος μαθαίνει κάθε βήμα της εταιρείας, χωρίς το δικό του όνομα.
        act(recruiter, stefApplication, "screen", null).andExpect(status().isOk());
        notifications(stef, false)
                .andExpect(jsonPath("$.content[0].type").value("APPLICATION_STATUS"))
                .andExpect(jsonPath("$.content[0].status").value("SCREENING"))
                .andExpect(jsonPath("$.content[0].candidate").doesNotExist())
                .andExpect(jsonPath("$.content[0].company.name").value("Comet Health"));

        Instant when = Instant.now().plus(Duration.ofDays(7));
        act(recruiter, stefApplication, "interviews", "{\"scheduledAt\": \"%s\"}".formatted(when))
                .andExpect(status().isCreated());
        notifications(stef, false)
                .andExpect(jsonPath("$.content[0].status").value("INTERVIEW"))
                .andExpect(jsonPath("$.content[0].interviewAt").isNotEmpty());

        act(recruiter, stefApplication, "offer", null).andExpect(status().isOk());
        notifications(stef, false)
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].status").value("OFFERED"));
        // Οι ενέργειες της εταιρείας δεν ειδοποιούν την ίδια την εταιρεία.
        assertThat(unread(recruiter)).isEqualTo(2);

        // Η αποδοχή καλύπτει τη μία θέση: η εταιρεία μαθαίνει και τα δύο, ο άλλος υποψήφιος ότι καλύφθηκε.
        act(stef, stefApplication, "accept-offer", null).andExpect(status().isOk());
        notifications(recruiter, false)
                .andExpect(jsonPath("$.content[0].type").value("POSTING_FILLED"))
                .andExpect(jsonPath("$.content[0].applicationUuid").doesNotExist())
                .andExpect(jsonPath("$.content[1].type").value("APPLICATION_STATUS"))
                .andExpect(jsonPath("$.content[1].status").value("HIRED"))
                .andExpect(jsonPath("$.content[1].candidate.fullName").value("Stef GalAxis"));
        notifications(basiliskm, false)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].type").value("POSTING_FILLED"))
                .andExpect(jsonPath("$.content[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.content[0].applicationUuid").value(basiliskmApplication));
        assertThat(unread(stef)).isEqualTo(3);
    }

    @Test
    void readOneOrAllAndOnlyYourOwn() throws Exception {
        String recruiter = bearer("pulsar");
        String application = apply(stef, postingOf("Pulsar Games"));
        String uuid = JsonPath.read(notifications(recruiter, true).andReturn().getResponse().getContentAsString(),
                "$.content[0].uuid");

        // Ειδοποίηση άλλου χρήστη: σαν να μην υπάρχει.
        mockMvc.perform(post("/api/notifications/" + uuid + "/read").header(AUTH, bearer("nebula")))
                .andExpect(status().isNotFound());

        long before = unread(recruiter);
        mockMvc.perform(post("/api/notifications/" + uuid + "/read").header(AUTH, recruiter))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.uuid").value(uuid))
                .andExpect(jsonPath("$.read").value(true));
        assertThat(unread(recruiter)).isEqualTo(before - 1);
        notifications(recruiter, true).andExpect(jsonPath("$.content[?(@.uuid == '%s')]".formatted(uuid)).isEmpty());
        notifications(recruiter, false).andExpect(jsonPath("$.content[?(@.uuid == '%s')].read".formatted(uuid)).value(true));

        // Η απόσυρση φτάνει στην εταιρεία· μετά «όλες διαβασμένες».
        act(stef, application, "withdraw", null).andExpect(status().isOk());
        notifications(recruiter, true)
                .andExpect(jsonPath("$.content[0].status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.content[0].candidate.fullName").value("Stef GalAxis"));
        mockMvc.perform(post("/api/notifications/read").header(AUTH, recruiter)).andExpect(status().isNoContent());
        assertThat(unread(recruiter)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM notifications n JOIN user_credentials c ON c.user_id = n.user_id
                WHERE c.username = 'pulsar' AND n.updated_by <> n.user_id""", Long.class)).isZero();

        // Το πολύ 50 ανά σελίδα· ο admin δεν έχει ειδοποιήσεις.
        mockMvc.perform(get("/api/notifications").param("size", "500").header(AUTH, recruiter))
                .andExpect(jsonPath("$.size").value(50));
        mockMvc.perform(get("/api/notifications").header(AUTH, bearer("admin"))).andExpect(status().isForbidden());
    }

    private ResultActions notifications(String token, boolean unreadOnly) throws Exception {
        return mockMvc.perform(get("/api/notifications").param("unread", String.valueOf(unreadOnly)).header(AUTH, token))
                .andExpect(status().isOk());
    }

    private long unread(String token) throws Exception {
        return ((Number) JsonPath.read(mockMvc.perform(get("/api/notifications/unread").header(AUTH, token))
                .andReturn().getResponse().getContentAsString(), "$.count")).longValue();
    }

    private ResultActions act(String token, String application, String action, String json) throws Exception {
        var request = post("/api/applications/" + application + "/" + action).header(AUTH, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }

    private String postingOf(String company) {
        return jdbc.queryForObject("""
                SELECT BIN_TO_UUID(p.uuid) FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE c.name = ? ORDER BY p.id LIMIT 1""", String.class, company);
    }

    private String apply(String token, String posting) throws Exception {
        String body = mockMvc.perform(multipart("/api/jobs/" + posting + "/applications")
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf",
                                "%PDF-1.7\nnotifications\n%%EOF".getBytes(StandardCharsets.US_ASCII)))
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
