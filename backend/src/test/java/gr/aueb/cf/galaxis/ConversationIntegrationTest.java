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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Συνομιλίες recruiter - υποψηφίου (V32), πάνω στις εταιρείες του demo. Κάθε test έχει δικό του ζευγάρι,
// αφού ένα ζευγάρι έχει μία μόνο συνομιλία.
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
class ConversationIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D };

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StandingJobs standingJobs;

    private String candidate;

    @BeforeEach
    void logIn() throws Exception {
        standingJobs.run(null);
        candidate = "Bearer " + token("stef");
    }

    @Test
    void theRecruiterStartsTheConversationAndBothWrite() throws Exception {
        String recruiter = "Bearer " + token("orbitpay");
        String application = apply(candidate, "stef", "Orbit Pay");
        String conversation = start(recruiter, application).andExpect(status().isOk())
                .andExpect(jsonPath("$.recruiter").value(true))
                .andExpect(jsonPath("$.other.fullName").value("Stef GalAxis"))
                .andExpect(jsonPath("$.company.name").value("Orbit Pay"))
                .andReturn().getResponse().getContentAsString();
        String uuid = JsonPath.read(conversation, "$.uuid");
        // Ξανά από την ίδια αίτηση: η ίδια συνομιλία.
        start(recruiter, application).andExpect(jsonPath("$.uuid").value(uuid));
        // Χωρίς μήνυμα δεν φαίνεται σε κανέναν.
        mockMvc.perform(get("/api/conversations").header("Authorization", candidate))
                .andExpect(jsonPath("$[?(@.uuid == '%s')]".formatted(uuid)).isEmpty());

        send(recruiter, uuid, "Hello Stef!", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.mine").value(true))
                .andExpect(jsonPath("$.body").value("Hello Stef!"));

        mockMvc.perform(get("/api/conversations").header("Authorization", candidate))
                .andExpect(jsonPath("$[?(@.uuid == '%s')].unread".formatted(uuid)).value(1))
                .andExpect(jsonPath("$[?(@.uuid == '%s')].recruiter".formatted(uuid)).value(false))
                .andExpect(jsonPath("$[?(@.uuid == '%s')].lastMessage.body".formatted(uuid)).value("Hello Stef!"));
        assertThat(unread(candidate)).isPositive();

        send(candidate, uuid, "Hi! Thank you.", null).andExpect(status().isCreated());
        mockMvc.perform(post("/api/conversations/" + uuid + "/read").header("Authorization", candidate))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/conversations/" + uuid).header("Authorization", candidate))
                .andExpect(jsonPath("$.unread").value(0));

        mockMvc.perform(get("/api/conversations/" + uuid + "/messages").header("Authorization", recruiter))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].body").value("Hello Stef!"))
                .andExpect(jsonPath("$[0].mine").value(true))
                .andExpect(jsonPath("$[1].body").value("Hi! Thank you."))
                .andExpect(jsonPath("$[1].mine").value(false));
        // Ο recruiter βλέπει ότι ο υποψήφιος διάβασε.
        mockMvc.perform(get("/api/conversations/" + uuid).header("Authorization", recruiter))
                .andExpect(jsonPath("$.otherReadAt").isNotEmpty());
        // Πιο παλιά σελίδα: πριν από το δεύτερο μήνυμα μένει μόνο το πρώτο.
        long second = ((Number) JsonPath.read(mockMvc.perform(get("/api/conversations/" + uuid + "/messages")
                .header("Authorization", recruiter)).andReturn().getResponse().getContentAsString(), "$[1].id")).longValue();
        mockMvc.perform(get("/api/conversations/" + uuid + "/messages").param("before", String.valueOf(second))
                        .header("Authorization", recruiter))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].body").value("Hello Stef!"));
    }

    @Test
    void onlyARecruiterOfTheCompanyStartsAndOnlyTheTwoSeeIt() throws Exception {
        String recruiter = "Bearer " + token("pulsar");
        String application = apply(candidate, "stef", "Pulsar Games");
        start(candidate, application).andExpect(status().isForbidden());
        String other = "Bearer " + token("nebula");
        start(other, application).andExpect(status().isNotFound());

        String uuid = JsonPath.read(start(recruiter, application).andReturn().getResponse().getContentAsString(), "$.uuid");
        send(recruiter, uuid, "Only for you", null).andExpect(status().isCreated());
        mockMvc.perform(get("/api/conversations/" + uuid).header("Authorization", other))
                .andExpect(status().isNotFound());
        send(other, uuid, "Hi", null).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/conversations").header("Authorization", "Bearer " + token("admin")))
                .andExpect(status().isForbidden());
    }

    @Test
    void filesAreCheckedByTheirContentAndOpenOnlyForTheTwo() throws Exception {
        String recruiter = "Bearer " + token("comethealth");
        String uuid = conversation(recruiter, "Comet Health");

        String sent = send(recruiter, uuid, null, new MockMultipartFile("file", "photo.png", "image/png", PNG))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body").doesNotExist())
                .andExpect(jsonPath("$.file.name").value("photo.png"))
                .andExpect(jsonPath("$.file.contentType").value("image/png"))
                .andReturn().getResponse().getContentAsString();
        long png = ((Number) JsonPath.read(sent, "$.id")).longValue();
        mockMvc.perform(get("/api/conversations/%s/messages/%d/file".formatted(uuid, png)).header("Authorization", candidate))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.startsWith("inline")));
        mockMvc.perform(get("/api/conversations/%s/messages/%d/file".formatted(uuid, png))
                        .header("Authorization", "Bearer " + token("nebula")))
                .andExpect(status().isNotFound());

        // Word: κατεβαίνει, δεν ανοίγει στον browser.
        String word = send(candidate, uuid, "My portfolio", new MockMultipartFile("file", "portfolio.docx",
                "application/octet-stream", office("word/document.xml")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.file.contentType").value(
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/conversations/%s/messages/%d/file".formatted(uuid,
                        ((Number) JsonPath.read(word, "$.id")).longValue())).header("Authorization", recruiter))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.startsWith("attachment")));

        // Το όνομα λέει PDF, το περιεχόμενο όχι.
        send(recruiter, uuid, null, new MockMultipartFile("file", "offer.pdf", "application/pdf", "MZ...".getBytes()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MessageFileInvalidArgument"));
        // Ένα ZIP που δεν είναι Word ή Excel.
        send(recruiter, uuid, null, new MockMultipartFile("file", "a.docx", "application/zip", office("other/a.txt")))
                .andExpect(status().isBadRequest());
        send(recruiter, uuid, "   ", null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MessageInvalidArgument"));
        send(recruiter, uuid, "x".repeat(4001), null).andExpect(status().isBadRequest());
        send(recruiter, uuid, "x".repeat(4000), null).andExpect(status().isCreated());
    }

    @Test
    void aMutedConversationDoesNotCountButStillShowsItsUnreadMessages() throws Exception {
        String recruiter = "Bearer " + token("quasar");
        String uuid = conversation(recruiter, "Quasar Cloud");
        send(recruiter, uuid, "Are you free on Monday?", null).andExpect(status().isCreated());
        long before = unread(candidate);

        mockMvc.perform(put("/api/conversations/" + uuid + "/mute").header("Authorization", candidate)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"muted\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.muted").value(true))
                .andExpect(jsonPath("$.unread").value(1));
        assertThat(unread(candidate)).isEqualTo(before - 1);
        // Η σίγαση είναι μόνο για όποιον την έβαλε.
        mockMvc.perform(get("/api/conversations/" + uuid).header("Authorization", recruiter))
                .andExpect(jsonPath("$.muted").value(false));

        mockMvc.perform(put("/api/conversations/" + uuid + "/mute").header("Authorization", candidate)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"muted\": false}"))
                .andExpect(jsonPath("$.muted").value(false));
        assertThat(unread(candidate)).isEqualTo(before);
    }

    @Test
    void deletedForMeComesBackWithTheNewMessagesOnlyAndForBothItIsGoneWithItsFiles() throws Exception {
        String recruiter = "Bearer " + token("nebula");
        String uuid = conversation(recruiter, "Nebula Labs");
        String sent = send(recruiter, uuid, "Our offer", new MockMultipartFile("file", "offer.png", "image/png", PNG))
                .andReturn().getResponse().getContentAsString();
        String path = jdbc.queryForObject("SELECT file_storage_path FROM messages WHERE id = ?", String.class,
                ((Number) JsonPath.read(sent, "$.id")).longValue());
        assertThat(Path.of("build/test-uploads").resolve(path)).exists();

        mockMvc.perform(delete("/api/conversations/" + uuid).header("Authorization", candidate))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/conversations").header("Authorization", candidate))
                .andExpect(jsonPath("$[?(@.uuid == '%s')]".formatted(uuid)).isEmpty());
        mockMvc.perform(get("/api/conversations").header("Authorization", recruiter))
                .andExpect(jsonPath("$[?(@.uuid == '%s')]".formatted(uuid)).isNotEmpty());

        send(recruiter, uuid, "Any news?", null).andExpect(status().isCreated());
        mockMvc.perform(get("/api/conversations/" + uuid + "/messages").header("Authorization", candidate))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].body").value("Any news?"));
        // Το αρχείο πριν από τη διαγραφή δεν το ανοίγει πια ο υποψήφιος.
        mockMvc.perform(get("/api/conversations/%s/messages/%d/file".formatted(uuid,
                        ((Number) JsonPath.read(sent, "$.id")).longValue())).header("Authorization", candidate))
                .andExpect(status().isNotFound());

        // Τη διαγράφουν και οι δύο: ό,τι ήταν πριν από την πρώτη διαγραφή σβήνεται, μαζί με το αρχείο.
        mockMvc.perform(delete("/api/conversations/" + uuid).header("Authorization", recruiter))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM messages m JOIN conversations c ON c.id = m.conversation_id "
                + "WHERE BIN_TO_UUID(c.uuid) = ? AND m.body = 'Our offer'", Integer.class, uuid)).isZero();
        assertThat(Path.of("build/test-uploads").resolve(path)).doesNotExist();
        mockMvc.perform(delete("/api/conversations/" + uuid).header("Authorization", candidate))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM conversations WHERE BIN_TO_UUID(uuid) = ?",
                Integer.class, uuid)).isZero();
    }

    @Test
    void theOtherPersonGetsTheMessageLiveAndTheStreamClosesOnLogout() throws Exception {
        String recruiter = "Bearer " + token("orbitpay");
        String listener = "Bearer " + token("basiliskm");
        String uuid = JsonPath.read(start(recruiter, apply(listener, "basiliskm", "Orbit Pay"))
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        MvcResult stream = mockMvc.perform(get("/api/events").header("Authorization", listener))
                .andExpect(request().asyncStarted())
                .andReturn();
        assertThat(stream.getResponse().getContentAsString()).contains("event:ready");

        send(recruiter, uuid, "Live hello", null).andExpect(status().isCreated());
        String events = stream.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(events).contains("event:message").contains("Live hello").contains("\"mine\":false");

        mockMvc.perform(post("/api/conversations/" + uuid + "/read").header("Authorization", recruiter))
                .andExpect(status().isNoContent());
        assertThat(stream.getResponse().getContentAsString()).contains("event:read");

        // Μετά την αποσύνδεση η σύνδεση κλείνει: τίποτα δεν φτάνει πια εκεί.
        mockMvc.perform(post("/api/auth/logout").header("Authorization", listener)).andExpect(status().isNoContent());
        send(recruiter, uuid, "After logout", null).andExpect(status().isCreated());
        assertThat(stream.getResponse().getContentAsString()).doesNotContain("After logout");
    }

    @Test
    void aDeletedAccountTakesItsConversationsAndFilesWithIt() throws Exception {
        // Ο Head of HR της Orbit Pay προσθέτει έναν recruiter, που γράφει στον υποψήφιο και μετά διαγράφεται.
        String hr = "Bearer " + token("orbitpay");
        long company = jdbc.queryForObject("SELECT id FROM companies WHERE name = 'Orbit Pay'", Long.class);
        String username = "chat_" + System.nanoTime();
        mockMvc.perform(post("/api/companies/%d/recruiters".formatted(company)).header("Authorization", hr)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"username": "%s", "email": "%s@example.com", "password": "Secret#123",
                                 "firstname": "Petros", "lastname": "Nikou"}
                                """.formatted(username, username)))
                .andExpect(status().isCreated());
        String recruiter = "Bearer " + login(username, "Secret#123");

        String uuid = JsonPath.read(start(recruiter, apply(candidate, "stef", "Orbit Pay"))
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        String sent = send(recruiter, uuid, "A file", new MockMultipartFile("file", "a.png", "image/png", PNG))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String path = jdbc.queryForObject("SELECT file_storage_path FROM messages WHERE id = ?", String.class,
                ((Number) JsonPath.read(sent, "$.id")).longValue());

        String admin = "Bearer " + token("admin");
        String user = jdbc.queryForObject("SELECT BIN_TO_UUID(u.uuid) FROM users u JOIN user_credentials c "
                + "ON c.user_id = u.id WHERE c.username = ?", String.class, username);
        mockMvc.perform(put("/api/users/" + user + "/deactivate").header("Authorization", admin))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/users/" + user).header("Authorization", admin))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM conversations WHERE BIN_TO_UUID(uuid) = ?",
                Integer.class, uuid)).isZero();
        assertThat(Files.exists(Path.of("build/test-uploads").resolve(path))).isFalse();
        mockMvc.perform(get("/api/conversations/" + uuid).header("Authorization", candidate))
                .andExpect(status().isNotFound());
    }

    // βοηθητικά

    private String conversation(String recruiter, String company) throws Exception {
        String application = apply(candidate, "stef", company);
        return JsonPath.read(start(recruiter, application).andReturn().getResponse().getContentAsString(), "$.uuid");
    }

    // Αίτηση στην πρώτη αγγελία της εταιρείας· αν υπάρχει ήδη, αυτή.
    private String apply(String token, String username, String company) throws Exception {
        String posting = jdbc.queryForObject("""
                SELECT BIN_TO_UUID(p.uuid) FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE c.name = ? ORDER BY p.id LIMIT 1""", String.class, company);
        String body = mockMvc.perform(multipart("/api/jobs/" + posting + "/applications")
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf",
                                "%PDF-1.7\nchat\n%%EOF".getBytes(StandardCharsets.US_ASCII)))
                        .header("Authorization", token))
                .andReturn().getResponse().getContentAsString();
        if (body.contains("\"uuid\"")) {
            return JsonPath.read(body, "$.uuid");
        }
        return jdbc.queryForObject("""
                SELECT BIN_TO_UUID(a.uuid) FROM applications a JOIN job_postings p ON p.id = a.posting_id
                WHERE BIN_TO_UUID(p.uuid) = ? AND a.candidate_id =
                      (SELECT u.id FROM users u JOIN user_credentials c ON c.user_id = u.id WHERE c.username = ?)""",
                String.class, posting, username);
    }

    private ResultActions start(String token, String application) throws Exception {
        return mockMvc.perform(post("/api/conversations").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"applicationUuid\": \"%s\"}".formatted(application)));
    }

    private ResultActions send(String token, String uuid, String body, MockMultipartFile file) throws Exception {
        var request = multipart("/api/conversations/" + uuid + "/messages").header("Authorization", token);
        if (body != null) {
            request.param("body", body);
        }
        if (file != null) {
            request.file(file);
        }
        return mockMvc.perform(request);
    }

    private long unread(String token) throws Exception {
        return ((Number) JsonPath.read(mockMvc.perform(get("/api/conversations/unread").header("Authorization", token))
                .andReturn().getResponse().getContentAsString(), "$.count")).longValue();
    }

    private String token(String username) throws Exception {
        return login(username, StandingUsers.PASSWORD);
    }

    private String login(String username, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private static byte[] office(String entry) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry(entry));
            zip.write("<x/>".getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }
}
