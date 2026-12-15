package gr.aueb.cf.galaxis;

import com.jayway.jsonpath.JsonPath;
import gr.aueb.cf.galaxis.authentication.AuthenticationService;
import gr.aueb.cf.galaxis.authentication.JwtService;
import gr.aueb.cf.galaxis.authentication.StandingUsers;
import gr.aueb.cf.galaxis.core.StandingJobs;
import gr.aueb.cf.galaxis.authentication.VerificationService;
import gr.aueb.cf.galaxis.model.User;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        // Base64 του "a-test-key-that-is-at-least-32-bytes-long!"
        "app.security.secret-key=YS10ZXN0LWtleS10aGF0LWlzLWF0LWxlYXN0LTMyLWJ5dGVzLWxvbmch",
        "app.security.jwt-expiration=600000",
        "app.admin.email=",
        "app.admin.password=",
        "app.storage.upload-dir=build/test-uploads"
})
class IdentityFlowIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    private static final String PASSWORD = "Secret#123";
    private static final String BROWSER = "Mozilla/5.0 (JUnit)";
    private static final String GENERIC_FAILURE = "Wrong username or password, or the account is temporarily locked.";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtService jwtService;
    @Autowired private RecordingMailSender mailbox;
    @Autowired private StandingUsers standingUsers;
    @Autowired private StandingJobs standingJobs;

    record Mail(List<String> to, String subject, String text, String html, boolean logo) {
        static Mail of(MimeMessage message) throws Exception {
            message.saveChanges();
            List<String> to = new ArrayList<>();
            for (var address : message.getAllRecipients()) {
                to.add(address.toString());
            }
            List<Part> leaves = new ArrayList<>();
            collect(message, leaves);
            String text = null;
            String html = null;
            boolean logo = false;
            for (Part part : leaves) {
                if (part.isMimeType("text/plain")) {
                    text = (String) part.getContent();
                } else if (part.isMimeType("text/html")) {
                    html = (String) part.getContent();
                } else if (part.isMimeType("image/png")) {
                    logo |= "<logo>".equals(((MimeBodyPart) part).getContentID());
                }
            }
            return new Mail(to, message.getSubject(), text, html, logo);
        }

        private static void collect(Part part, List<Part> leaves) throws Exception {
            if (part.getContent() instanceof MimeMultipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    collect(multipart.getBodyPart(i), leaves);
                }
            } else {
                leaves.add(part);
            }
        }
    }

    static class RecordingMailSender extends JavaMailSenderImpl {
        private final Map<String, BlockingQueue<Mail>> inboxes = new ConcurrentHashMap<>();

        @Override
        protected void doSend(MimeMessage[] mimeMessages, Object[] originalMessages) {
            try {
                for (MimeMessage message : mimeMessages) {
                    Mail mail = Mail.of(message);
                    for (String to : mail.to()) {
                        inbox(to).add(mail);
                    }
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        Mail next(String to, Duration wait) throws InterruptedException {
            return inbox(to).poll(wait.toMillis(), TimeUnit.MILLISECONDS);
        }

        private BlockingQueue<Mail> inbox(String to) {
            return inboxes.computeIfAbsent(to, address -> new LinkedBlockingQueue<>());
        }
    }

    @TestConfiguration
    static class MailboxConfig {
        @Bean
        @Primary
        RecordingMailSender recordingMailSender() {
            RecordingMailSender sender = new RecordingMailSender();
            // Χωρίς mail.from το Message-ID ψάχνει το πλήρες όνομα του υπολογιστή στο DNS· με αργό DNS αυτό
            // παίρνει ~10" και το email δεν προλαβαίνει την αναμονή του test.
            sender.getJavaMailProperties().setProperty("mail.from", "no-reply@galaxis.local");
            return sender;
        }
    }

    // βοηθητικά

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private long valueId(String ucode) {
        return jdbc.queryForObject("SELECT id FROM code_list_values WHERE ucode = ?", Long.class, ucode);
    }

    private ResultActions requestSignupCode(String username, String email) throws Exception {
        String body = """
                {"username": "%s", "email": "%s", "firstname": "Maria", "lastname": "Papadopoulou",
                 "employmentStatusId": %d, "jobCategoryIds": [%d], %s, "language": "el"}
                """.formatted(username, email, valueId("EMP_FULL_TIME"), valueId("CAT_BACKEND"), personalDetails());
        return mockMvc.perform(post("/api/auth/register/code").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("User-Agent", BROWSER));
    }

    private String personalDetails() {
        return """
                "birthDate": "1990-05-01", "cityId": %d,
                "technologies": [{"technologyId": %d, "level": 6}, {"technologyId": %d, "level": 9}]"""
                .formatted(valueId("CITY_ATHENS"), valueId("TECH_JAVA"), valueId("TECH_KOTLIN"));
    }

    private ResultActions requestResetCode(String email, String language) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset/code").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"%s\", \"language\": \"%s\"}".formatted(email, language))
                .header("User-Agent", BROWSER));
    }

    private static String verificationId(ResultActions started) throws Exception {
        return JsonPath.read(started.andReturn().getResponse().getContentAsString(), "$.verificationId");
    }

    private Mail mailTo(String email, Duration wait) throws InterruptedException {
        return mailbox.next(User.normalizeEmail(email), wait);
    }

    private static String codeIn(Mail mail) {
        assertThat(mail).as("the email with the code").isNotNull();
        Matcher digits = Pattern.compile("[0-9]{5}").matcher(mail.text());
        assertThat(digits.find()).as("a 5-digit code in the email").isTrue();
        return digits.group();
    }

    private String codeSentTo(String email) throws InterruptedException {
        return codeIn(mailTo(email, Duration.ofSeconds(10)));
    }

    private ResultActions verify(String verificationId, String code) throws Exception {
        return mockMvc.perform(post("/api/auth/verifications/" + verificationId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"%s\"}".formatted(code)));
    }

    private String verifiedToken(String verificationId, String email) throws Exception {
        ResultActions verified = verify(verificationId, codeSentTo(email)).andExpect(status().isOk());
        return JsonPath.read(verified.andReturn().getResponse().getContentAsString(), "$.verificationToken");
    }

    private ResultActions completeRegistration(String username, String email, String token) throws Exception {
        String body = """
                {"username": "%s", "email": "%s", "password": "%s", "confirmPassword": "%s", "firstname": "Maria",
                 "lastname": "Papadopoulou", "employmentStatusId": %d, "jobCategoryIds": [%d, %d], "verificationToken": "%s",
                 %s, "language": "el"}
                """.formatted(username, email, PASSWORD, PASSWORD, valueId("EMP_FULL_TIME"), valueId("CAT_FRONTEND"),
                valueId("CAT_BACKEND"), token, personalDetails());
        return mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("User-Agent", BROWSER));
    }

    private ResultActions register(String username, String email) throws Exception {
        String id = verificationId(requestSignupCode(username, email).andExpect(status().isAccepted()));
        ResultActions registered = completeRegistration(username, email, verifiedToken(id, email));
        if (registered.andReturn().getResponse().getStatus() == 201) {
            assertThat(mailTo(email, Duration.ofSeconds(10))).as("the welcome email").isNotNull();
        }
        return registered;
    }

    private ResultActions resetPassword(String token, String password, String confirm) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"verificationToken": "%s", "password": "%s", "confirmPassword": "%s"}
                        """.formatted(token, password, confirm))
                .header("User-Agent", BROWSER));
    }

    private static String wrongCode(String right) {
        return right.equals("11111") ? "22222" : "11111";
    }

    private static byte[] pdf(String text) {
        return ("%PDF-1.7\n" + text + "\n%%EOF").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    @Test
    void theGithubAccountOfTheSignupChangesInTheAccountAndShowsToTheCompany() throws Exception {
        standingJobs.run(null);
        String username = unique("gh");
        String email = username + "@example.com";
        String id = verificationId(requestSignupCode(username, email).andExpect(status().isAccepted()));
        String body = """
                {"username": "%s", "email": "%s", "password": "%s", "confirmPassword": "%s", "firstname": "Maria",
                 "lastname": "Papadopoulou", "employmentStatusId": %d, "jobCategoryIds": [%d], "verificationToken": "%s",
                 %s, "githubUsername": "%s", "language": "el"}
                """;
        // Λάθος username του GitHub: 400 πριν από οτιδήποτε.
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(username, email, PASSWORD, PASSWORD, valueId("EMP_FULL_TIME"),
                                valueId("CAT_BACKEND"), "x", personalDetails(), "https://github.com/maria")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.githubUsername").exists());
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(username, email, PASSWORD, PASSWORD, valueId("EMP_FULL_TIME"),
                                valueId("CAT_BACKEND"), verifiedToken(id, email), personalDetails(), "Maria-P")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.githubUsername").value("Maria-P"));
        String token = "Bearer " + tokenOf(login(username, PASSWORD).andExpect(status().isOk()));

        // Η εταιρεία βλέπει τον λογαριασμό GitHub στην αίτηση.
        String job = jdbc.queryForObject("""
                SELECT BIN_TO_UUID(p.uuid) FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE c.name = 'Orbit Pay' ORDER BY p.id LIMIT 1""", String.class);
        String application = JsonPath.read(mockMvc.perform(multipart("/api/jobs/" + job + "/applications")
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf", pdf("gh")))
                        .header("Authorization", token))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        String employer = "Bearer " + tokenOf(login("orbitpay", StandingUsers.PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(get("/api/applications/" + application).header("Authorization", employer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidateGithub").value("Maria-P"));

        // Από τον λογαριασμό: άλλο username, λάθος μορφή → 400, κενό → σβήνεται.
        String account = """
                {"firstname": "Maria", "lastname": "Papadopoulou", "employmentStatusId": %d, "jobCategoryIds": [%d],
                 %s, "githubUsername": "%s"}""";
        mockMvc.perform(put("/api/account").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(account.formatted(valueId("EMP_FULL_TIME"), valueId("CAT_BACKEND"), personalDetails(), "maria-dev")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.githubUsername").value("maria-dev"));
        mockMvc.perform(put("/api/account").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(account.formatted(valueId("EMP_FULL_TIME"), valueId("CAT_BACKEND"), personalDetails(), "maria--dev")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.githubUsername").exists());
        mockMvc.perform(put("/api/account").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(account.formatted(valueId("EMP_FULL_TIME"), valueId("CAT_BACKEND"), personalDetails(), "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.githubUsername").doesNotExist());

        // Και η βάση αρνείται ό,τι δεν είναι username του GitHub.
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE user_details d JOIN user_credentials c ON c.user_id = d.user_id
                SET d.github_username = '-bad' WHERE c.username = ?""", username.toLowerCase()))
                .hasMessageContaining("ck_user_details_github");
    }

    @Test
    void theCvGivenAtSignupGoesIntoTheAccountAndEveryApplicationKeepsItsOwnCopy() throws Exception {
        standingJobs.run(null);
        String username = unique("cv");
        String email = username + "@example.com";
        String id = verificationId(requestSignupCode(username, email).andExpect(status().isAccepted()));
        String body = """
                {"username": "%s", "email": "%s", "password": "%s", "confirmPassword": "%s", "firstname": "Maria",
                 "lastname": "Papadopoulou", "employmentStatusId": %d, "jobCategoryIds": [%d], "verificationToken": "%s",
                 %s, "language": "el"}
                """.formatted(username, email, PASSWORD, PASSWORD, valueId("EMP_FULL_TIME"), valueId("CAT_BACKEND"),
                verifiedToken(id, email), personalDetails());
        byte[] first = pdf("first");

        // Η εγγραφή με βιογραφικό: multipart, με τα ίδια στοιχεία στο μέρος data.
        mockMvc.perform(multipart("/api/auth/register")
                        .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE,
                                body.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("cv", "Μαρία CV.pdf", "application/pdf", first))
                        .header("User-Agent", BROWSER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cvFileName").value("Μαρία CV.pdf"))
                .andExpect(jsonPath("$.cvSizeBytes").value(first.length));
        String token = "Bearer " + tokenOf(login(username, PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(get("/api/account/cv").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(first));

        // Αίτηση χωρίς αρχείο: παίρνει αντίγραφο του βιογραφικού του λογαριασμού.
        String job = jdbc.queryForObject("""
                SELECT BIN_TO_UUID(p.uuid) FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE c.name = 'Orbit Pay' ORDER BY p.id LIMIT 1""", String.class);
        String application = JsonPath.read(mockMvc.perform(multipart("/api/jobs/" + job + "/applications")
                        .param("coverLetter", "Hello").header("Authorization", token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cvFileName").value("Μαρία CV.pdf"))
                .andReturn().getResponse().getContentAsString(), "$.uuid");

        // Νέο βιογραφικό στον λογαριασμό, και μετά καθόλου: η αίτηση κρατά αυτό που στάλθηκε.
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/account/cv")
                        .file(new MockMultipartFile("file", "new.pdf", "application/pdf", pdf("second")))
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cvFileName").value("new.pdf"));
        mockMvc.perform(delete("/api/account/cv").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cvFileName").doesNotExist());
        mockMvc.perform(get("/api/account/cv").header("Authorization", token)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/applications/" + application + "/cv").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(first));

        // Χωρίς βιογραφικό πουθενά, η επόμενη αίτηση το ζητά.
        String other = jdbc.queryForObject("""
                SELECT BIN_TO_UUID(p.uuid) FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE c.name = 'Quasar Cloud' ORDER BY p.id LIMIT 1""", String.class);
        mockMvc.perform(multipart("/api/jobs/" + other + "/applications").header("Authorization", token))
                .andExpect(status().isBadRequest());

        // Ο εργοδότης δεν κρατά βιογραφικό.
        String employer = "Bearer " + tokenOf(login("orbitpay", StandingUsers.PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/account/cv")
                        .file(new MockMultipartFile("file", "x.pdf", "application/pdf", first))
                        .header("Authorization", employer))
                .andExpect(status().isForbidden());
    }

    @Test
    void theDemoCompaniesHaveTheirOpenJobsOnlyOnce() throws Exception {
        standingJobs.run(null);

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM job_postings p
                JOIN companies c ON c.id = p.company_id JOIN code_list_values s ON s.id = p.status_id
                WHERE s.ucode = 'JOB_OPEN'
                  AND c.name IN ('Nebula Labs', 'Orbit Pay', 'Comet Health', 'Pulsar Games', 'Quasar Cloud')""",
                Integer.class)).isEqualTo(20);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recruiter_profiles WHERE is_hr = 1", Integer.class))
                .isGreaterThanOrEqualTo(5);
        login("orbitpay", StandingUsers.PASSWORD).andExpect(status().isOk());
    }

    @Test
    void theStandingUsersAreThereAndLogIn() throws Exception {
        standingUsers.run(null);

        for (String username : List.of("admin", "basiliskm", "stef")) {
            login(username, StandingUsers.PASSWORD).andExpect(status().isOk());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_credentials WHERE username IN ('admin', 'basiliskm', 'stef')",
                Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForList("""
                SELECT v.ucode FROM user_roles r
                JOIN user_credentials c ON c.user_id = r.user_id JOIN code_list_values v ON v.id = r.role_id
                WHERE c.username IN ('basiliskm', 'stef')""", String.class))
                .containsExactly("ROLE_CANDIDATE", "ROLE_CANDIDATE");
        assertThat(jdbc.queryForObject("""
                SELECT v.ucode FROM user_job_categories j
                JOIN user_credentials c ON c.user_id = j.user_id JOIN code_list_values v ON v.id = j.job_category_id
                WHERE c.username = 'stef'""", String.class)).isEqualTo("CAT_FULL_STACK");
        assertThat(jdbc.queryForObject("SELECT created_by FROM users WHERE id = ?", Long.class, userId("basiliskm")))
                .isZero();
    }

    @Test
    void aLoginRightAfterALogoutGetsATokenThatWorks() throws Exception {
        String username = unique("quick");
        register(username, username + "@example.com").andExpect(status().isCreated());
        String first = tokenOf(login(username, PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + first))
                .andExpect(status().isNoContent());
        // Η αποσύνδεση ακυρώνει ως την αρχή ενός δευτερολέπτου που δεν έχει έρθει ακόμη.
        jdbc.update("UPDATE user_credentials SET tokens_valid_after = tokens_valid_after + INTERVAL 5 SECOND "
                + "WHERE username = ?", username.toLowerCase());

        String second = tokenOf(login(username, PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + second)).andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + first))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, password))
                .header("User-Agent", BROWSER));
    }

    private String tokenOf(ResultActions login) throws Exception {
        return JsonPath.read(login.andReturn().getResponse().getContentAsString(), "$.token");
    }

    private long userId(String username) {
        return jdbc.queryForObject("SELECT user_id FROM user_credentials WHERE username = ?", Long.class, username);
    }

    private List<String> events(long userId) {
        return jdbc.queryForList("""
                SELECT v.ucode FROM user_log l JOIN code_list_values v ON v.id = l.event_id
                WHERE l.user_id = ? ORDER BY l.id""", String.class, userId);
    }

    private static long number(Map<String, Object> row, String column) {
        return ((Number) row.get(column)).longValue();
    }

    // εγγραφή

    @Test
    void signupWritesTheTablesAndASignupLineAllBySystem() throws Exception {
        String username = unique("maria");

        register(username, username + "@Example.com")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.email").value(username + "@example.com"))
                .andExpect(jsonPath("$.type").value("CANDIDATE"))
                .andExpect(jsonPath("$.admin").value(false))
                .andExpect(jsonPath("$.employmentStatus").value("EMP_FULL_TIME"))
                .andExpect(jsonPath("$.jobCategories[0]").value("CAT_BACKEND"))
                .andExpect(jsonPath("$.jobCategories[1]").value("CAT_FRONTEND"))
                .andExpect(jsonPath("$.birthDate").value("1990-05-01"))
                .andExpect(jsonPath("$.city").value("CITY_ATHENS"))
                .andExpect(jsonPath("$.technologies[0].technology.ucode").value("TECH_JAVA"))
                .andExpect(jsonPath("$.technologies[0].level").value(6))
                .andExpect(jsonPath("$.technologies[1].level").value(9));

        long id = userId(username);
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT c.password_hash, a.ucode AS status, r.ucode AS role,
                       u.created AS u_created, u.created_by AS u_by, d.created_by AS d_by,
                       c.created_by AS c_by, ur.created_by AS r_by
                FROM users u
                JOIN user_details d ON d.user_id = u.id
                JOIN user_credentials c ON c.user_id = u.id
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN code_list_values a ON a.id = d.active_id
                JOIN code_list_values r ON r.id = ur.role_id
                WHERE u.id = ?""", id);

        assertThat((String) row.get("password_hash")).startsWith("$2").doesNotContain(PASSWORD);
        assertThat(row.get("status")).isEqualTo("ACC_ACTIVE");
        assertThat(row.get("role")).isEqualTo("ROLE_CANDIDATE");
        assertThat(row.get("u_created")).isNotNull();
        assertThat(List.of(number(row, "u_by"), number(row, "d_by"), number(row, "c_by"), number(row, "r_by")))
                .containsOnly(0L);

        Map<String, Object> log = jdbc.queryForMap("""
                SELECT v.ucode AS event, l.ip, l.user_agent, l.log_date, l.created_by
                FROM user_log l JOIN code_list_values v ON v.id = l.event_id WHERE l.user_id = ?""", id);
        assertThat(log.get("event")).isEqualTo("SIGNUP");
        assertThat(log.get("ip")).isEqualTo("127.0.0.1");
        assertThat(log.get("user_agent")).isEqualTo(BROWSER);
        assertThat(log.get("log_date")).isNotNull();
        assertThat(number(log, "created_by")).isZero();

        // Δύο ειδικότητες, δύο γραμμές, υπογεγραμμένες κι αυτές από τον system.
        assertThat(jdbc.queryForList("""
                SELECT v.ucode FROM user_job_categories j JOIN code_list_values v ON v.id = j.job_category_id
                WHERE j.user_id = ? AND j.created_by = 0 ORDER BY v.ucode""", String.class, id))
                .containsExactly("CAT_BACKEND", "CAT_FRONTEND");

        assertThat(jdbc.queryForList("""
                SELECT CONCAT(t.ucode, ' ', ut.level) FROM user_technologies ut
                JOIN code_list_values t ON t.id = ut.technology_id
                WHERE ut.user_id = ? AND ut.created_by = 0 ORDER BY t.ucode""", String.class, id))
                .containsExactly("TECH_JAVA 6", "TECH_KOTLIN 9");
    }

    @Test
    void theDatabaseRefusesAFourthSpecialtyAndAValueOfAnotherList() throws Exception {
        String username = unique("eleni");
        register(username, username + "@example.com").andExpect(status().isCreated());
        long id = userId(username);
        String insert = "INSERT INTO user_job_categories (user_id, job_category_id) VALUES (?, ?)";

        jdbc.update(insert, id, valueId("CAT_MOBILE"));
        assertThatThrownBy(() -> jdbc.update(insert, id, valueId("CAT_DEVOPS_CLOUD")))
                .hasMessageContaining("at most 3 specialisations");
        assertThatThrownBy(() -> jdbc.update("UPDATE user_job_categories SET job_category_id = ? WHERE user_id = ? LIMIT 1",
                valueId("ROLE_ADMIN"), id))
                .hasMessageContaining("not a value of list JOB_CATEGORY");
    }

    @Test
    void aSuccessfulSignupSendsAWelcomeEmailWithTheLogo() throws Exception {
        String username = unique("nikos");
        String email = username + "@example.com";

        String id = verificationId(requestSignupCode(username, email).andExpect(status().isAccepted()));
        completeRegistration(username, email, verifiedToken(id, email)).andExpect(status().isCreated());

        Mail welcome = mailTo(email, Duration.ofSeconds(10));
        assertThat(welcome).as("the welcome email").isNotNull();
        assertThat(welcome.subject()).isEqualTo("Καλώς ήρθες στο GalAxis, Maria!");
        assertThat(welcome.html()).contains("cid:logo").contains(username).contains("Backend");
        assertThat(welcome.text()).contains(username);
        // Το λογότυπο ταξιδεύει μέσα στο email, ως PNG.
        assertThat(welcome.logo()).as("the logo as an inline PNG").isTrue();
    }

    @Test
    void theSameEmailOrUsernameIsRefusedBeforeAnyCodeIsSent() throws Exception {
        String username = unique("eleni");
        register(username, username + "@example.com").andExpect(status().isCreated());
        String otherEmail = unique("other") + "@example.com";

        requestSignupCode(unique("other"), username.toUpperCase() + "@EXAMPLE.COM")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EmailAlreadyExists"));
        requestSignupCode(username.toUpperCase(), otherEmail)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UsernameAlreadyExists"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM verification_codes WHERE email = ?", Integer.class,
                otherEmail)).isZero();
        assertThat(mailTo(otherEmail, Duration.ofMillis(500))).isNull();
    }

    @Test
    void aValueOfTheWrongListIsRefused() throws Exception {
        String body = """
                {"username": "%s", "email": "%s@example.com", "firstname": "A", "lastname": "B",
                 "employmentStatusId": %d, "jobCategoryIds": [%d], %s}
                """.formatted(unique("x"), unique("x"), valueId("ROLE_ADMIN"), valueId("CAT_BACKEND"), personalDetails());

        mockMvc.perform(post("/api/auth/register/code").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EmploymentStatusInvalidArgument"));
    }

    // ο κωδικός του email

    @Test
    void theCodeArrivesByEmailInTheLanguageOfTheScreenAndOnlyItsHashIsStored() throws Exception {
        String username = unique("sofia");
        String email = username + "@Example.com";

        String id = verificationId(requestSignupCode(username, email)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.resendAfterSeconds").value(VerificationService.RESEND_AFTER.toSeconds()))
                .andExpect(jsonPath("$.expiresAt").exists()));
        Mail mail = mailTo(email, Duration.ofSeconds(10));
        String code = codeIn(mail);

        assertThat(mail.to()).containsExactly(email.toLowerCase());
        assertThat(mail.subject()).contains("εγγραφής");
        assertThat(mail.text()).contains("10 λεπτά");
        assertThat(mail.html()).contains("Κωδικός εκτόξευσης").contains(">" + code + "<");
        assertThat(mail.logo()).isTrue();

        Map<String, Object> row = jdbc.queryForMap("""
                SELECT p.ucode AS purpose, v.code_hash, v.user_id, v.attempts, v.verified_at, v.used_at, v.ip,
                       v.user_agent, v.created_by
                FROM verification_codes v JOIN code_list_values p ON p.id = v.purpose_id
                WHERE v.uuid = UUID_TO_BIN(?)""", id);
        assertThat(row.get("purpose")).isEqualTo("VER_SIGNUP");
        assertThat((String) row.get("code_hash")).startsWith("$2").doesNotContain(code);
        assertThat(row.get("user_id")).as("no user before the last step").isNull();
        assertThat(number(row, "attempts")).isZero();
        assertThat(row.get("verified_at")).isNull();
        assertThat(row.get("ip")).isEqualTo("127.0.0.1");
        assertThat(row.get("user_agent")).isEqualTo(BROWSER);
        assertThat(number(row, "created_by")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_credentials WHERE username = ?", Integer.class,
                username)).isZero();

        String token = JsonPath.read(verify(id, code).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(), "$.verificationToken");
        completeRegistration(username, email, token).andExpect(status().isCreated());

        Map<String, Object> used = jdbc.queryForMap("""
                SELECT verified_at, used_at, token_hash FROM verification_codes WHERE uuid = UUID_TO_BIN(?)""", id);
        assertThat(used.get("verified_at")).isNotNull();
        assertThat(used.get("used_at")).isNotNull();
        assertThat((String) used.get("token_hash")).hasSize(64).isNotEqualTo(token);
    }

    @Test
    void fiveWrongCodesBlockTheCodeEvenForTheRightOne() throws Exception {
        String username = unique("petros");
        String email = username + "@example.com";
        String id = verificationId(requestSignupCode(username, email).andExpect(status().isAccepted()));
        String right = codeSentTo(email);

        for (int i = 1; i < VerificationService.MAX_ATTEMPTS; i++) {
            verify(id, wrongCode(right))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VERIFICATION_CODE_INVALID"));
        }
        verify(id, wrongCode(right))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_BLOCKED"));
        verify(id, right)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_BLOCKED"));

        assertThat(jdbc.queryForObject("SELECT attempts FROM verification_codes WHERE uuid = UUID_TO_BIN(?)",
                Integer.class, id)).isEqualTo(VerificationService.MAX_ATTEMPTS);
    }

    @Test
    void anUnknownVerificationIsReportedAsExpired() throws Exception {
        verify(UUID.randomUUID().toString(), "12345")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
    }

    @Test
    void aNewCodeOnlyAfterAMinute() throws Exception {
        String username = unique("dimitra");
        String email = username + "@example.com";
        String id = verificationId(requestSignupCode(username, email).andExpect(status().isAccepted()));

        requestSignupCode(username, email)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("VERIFICATION_TOO_MANY_REQUESTS"));

        // Η άρνηση δεν χαλά τον κωδικό που ήδη έφυγε.
        verify(id, codeSentTo(email)).andExpect(status().isOk());
    }

    @Test
    void theEmailTokenIsForTheVerifiedEmailOnly() throws Exception {
        String username = unique("lena");
        String email = username + "@example.com";
        String token = verifiedToken(verificationId(requestSignupCode(username, email)
                .andExpect(status().isAccepted())), email);

        completeRegistration(username, unique("someone-else") + "@example.com", token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_TOKEN_INVALID"));
        // Ούτε για «Ξέχασες τον κωδικό;»: το token είναι μόνο για εγγραφή.
        resetPassword(token, "Newer#456", "Newer#456")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_TOKEN_INVALID"));

        String taken = unique("taken");
        register(taken, taken + "@example.com").andExpect(status().isCreated());
        completeRegistration(taken, email, token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UsernameAlreadyExists"));
        completeRegistration(username, email, token).andExpect(status().isCreated());
    }

    // login

    @Test
    void aWrongPasswordAndAnUnknownUserGetTheSameAnswerAndAreLogged() throws Exception {
        String username = unique("nikos");
        register(username, username + "@example.com").andExpect(status().isCreated());
        int anonymousFailures = jdbc.queryForObject("SELECT COUNT(*) FROM user_log WHERE user_id IS NULL", Integer.class);

        login(username, "Wrong#123")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.description").value(GENERIC_FAILURE));
        login(unique("nobody"), "Wrong#123")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.description").value(GENERIC_FAILURE));

        long id = userId(username);
        assertThat(events(id)).containsExactly("SIGNUP", "LOGIN_FAIL");
        assertThat(jdbc.queryForObject("SELECT failed_attempts FROM user_credentials WHERE user_id = ?", Integer.class, id))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_log WHERE user_id IS NULL", Integer.class))
                .isEqualTo(anonymousFailures + 1);
    }

    @Test
    void repeatedWrongPasswordsLockTheLoginEvenForTheRightPassword() throws Exception {
        String username = unique("kostas");
        register(username, username + "@example.com").andExpect(status().isCreated());

        for (int i = 0; i < AuthenticationService.MAX_FAILED_ATTEMPTS; i++) {
            login(username, "Wrong#123").andExpect(status().isUnauthorized());
        }
        login(username, PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.description").value(GENERIC_FAILURE));

        long id = userId(username);
        assertThat(jdbc.queryForObject("SELECT locked_until FROM user_credentials WHERE user_id = ?", Object.class, id))
                .isNotNull();
        assertThat(events(id)).filteredOn("LOGIN_FAIL"::equals).hasSize(AuthenticationService.MAX_FAILED_ATTEMPTS + 1);
        assertThat(events(id)).doesNotContain("LOGIN_OK");
    }

    @Test
    void anInactiveAccountIsToldOnlyToWhoeverKnowsThePassword() throws Exception {
        String username = unique("anna");
        register(username, username + "@example.com").andExpect(status().isCreated());
        jdbc.update("UPDATE user_details SET active_id = ? WHERE user_id = ?", valueId("ACC_INACTIVE"), userId(username));

        login(username, "Wrong#123")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        login(username, PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        assertThat(events(userId(username))).doesNotContain("LOGIN_OK");
    }

    @Test
    void loginGivesTheClaimsAndLogoutRevokesTheTokenAsTheRealUser() throws Exception {
        String username = unique("giorgos");
        register(username, username + "@example.com").andExpect(status().isCreated());
        long id = userId(username);

        // Login και με email, όπως κι αν γραφτεί.
        String token = tokenOf(login(username.toUpperCase() + "@Example.com", PASSWORD).andExpect(status().isOk()));

        Claims claims = jwtService.parse(token);
        String uuid = jdbc.queryForObject("SELECT BIN_TO_UUID(uuid) FROM users WHERE id = ?", String.class, id);
        assertThat(claims.getSubject()).isEqualTo(uuid);
        assertThat(claims.get(JwtService.CLAIM_USER_ID, Number.class).longValue()).isEqualTo(id);
        assertThat(claims.get(JwtService.CLAIM_ROLES, List.class)).containsExactly("ROLE_CANDIDATE");

        Map<String, Object> afterLogin = jdbc.queryForMap(
                "SELECT last_login, failed_attempts, updated_by FROM user_credentials WHERE user_id = ?", id);
        assertThat(afterLogin.get("last_login")).isNotNull();
        assertThat(number(afterLogin, "failed_attempts")).isZero();
        assertThat(number(afterLogin, "updated_by")).as("login: nobody logged in yet → system").isZero();

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username));

        mockMvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token)
                        .header("User-Agent", BROWSER))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));

        assertThat(events(id)).containsExactly("SIGNUP", "LOGIN_OK", "LOGOUT");
        assertThat(jdbc.queryForObject("SELECT updated_by FROM user_credentials WHERE user_id = ?", Long.class, id))
                .isEqualTo(id);
        assertThat(jdbc.queryForObject("""
                SELECT l.created_by FROM user_log l JOIN code_list_values v ON v.id = l.event_id
                WHERE l.user_id = ? AND v.ucode = 'LOGOUT'""", Long.class, id))
                .isEqualTo(id);
    }

    // «Ξέχασες τον κωδικό;»

    @Test
    void aPasswordResetChangesThePasswordLogsEveryoneOutAndLiftsTheLock() throws Exception {
        String username = unique("christos");
        String email = username + "@example.com";
        register(username, email).andExpect(status().isCreated());
        long id = userId(username);
        String oldToken = tokenOf(login(username, PASSWORD).andExpect(status().isOk()));
        for (int i = 0; i < AuthenticationService.MAX_FAILED_ATTEMPTS; i++) {
            login(username, "Wrong#123").andExpect(status().isUnauthorized());
        }

        Mail mail;
        String verification = verificationId(requestResetCode(email.toUpperCase(), "en")
                .andExpect(status().isAccepted()));
        mail = mailTo(email, Duration.ofSeconds(10));
        assertThat(mail.subject()).isEqualTo("GalAxis: your password reset code");
        String token = JsonPath.read(verify(verification, codeIn(mail)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.verificationToken");

        resetPassword(token, "Newer#456", "Newer#457")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.passwordConfirmed").exists());
        resetPassword(token, "Newer#456", "Newer#456").andExpect(status().isNoContent());
        resetPassword(token, "Third#789", "Third#789")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_TOKEN_INVALID"));

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + oldToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));
        login(username, PASSWORD).andExpect(status().isUnauthorized());
        // Ο λογαριασμός ήταν κλειδωμένος: με τον νέο κωδικό μπαίνει αμέσως.
        login(username, "Newer#456").andExpect(status().isOk());

        assertThat(events(id)).contains("PASSWORD_RESET");
        assertThat(jdbc.queryForObject("""
                SELECT v.user_id FROM verification_codes v WHERE v.uuid = UUID_TO_BIN(?)""", Long.class, verification))
                .isEqualTo(id);
    }

    @Test
    void anUnknownEmailGetsTheSameAnswerButNoEmail() throws Exception {
        String email = unique("nobody") + "@example.com";

        String verification = verificationId(requestResetCode(email, "el")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.resendAfterSeconds").value(VerificationService.RESEND_AFTER.toSeconds())));

        assertThat(mailTo(email, Duration.ofSeconds(1))).isNull();
        assertThat(jdbc.queryForObject("SELECT user_id FROM verification_codes WHERE uuid = UUID_TO_BIN(?)",
                Long.class, verification)).isNull();
        requestResetCode(email, "el").andExpect(status().isTooManyRequests());
    }

    @Test
    void anInactiveAccountGetsNoResetEmail() throws Exception {
        String username = unique("vasso");
        String email = username + "@example.com";
        register(username, email).andExpect(status().isCreated());
        jdbc.update("UPDATE user_details SET active_id = ? WHERE user_id = ?", valueId("ACC_INACTIVE"), userId(username));

        requestResetCode(email, "en").andExpect(status().isAccepted());

        assertThat(mailTo(email, Duration.ofSeconds(1))).isNull();
    }

    @Test
    void theRegistrationListsAreServedWithoutLogin() throws Exception {
        mockMvc.perform(get("/api/code-lists/EMPLOYMENT_STATUS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].ucode").value("EMP_FULL_TIME"));
        mockMvc.perform(get("/api/code-lists/job_category"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.ucode == 'CAT_BACKEND')].description").value("Backend"));
        mockMvc.perform(get("/api/code-lists/NO_SUCH_LIST"))
                .andExpect(status().isNotFound());
    }

    // διαγραφή λογαριασμού από τον admin

    @Test
    void theAdminDeletesADeactivatedCandidateAndTheApplicationStaysWithTheCompanyWithoutAName() throws Exception {
        standingJobs.run(null);
        String username = unique("gone");
        String email = username + "@example.com";
        String uuid = JsonPath.read(register(username, email).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        String token = "Bearer " + tokenOf(login(username, PASSWORD).andExpect(status().isOk()));
        String job = jdbc.queryForObject("""
                SELECT BIN_TO_UUID(p.uuid) FROM job_postings p JOIN companies c ON c.id = p.company_id
                WHERE c.name = 'Orbit Pay' ORDER BY p.id LIMIT 1""", String.class);
        String application = JsonPath.read(mockMvc.perform(multipart("/api/jobs/" + job + "/applications")
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf", pdf("gone")))
                        .param("coverLetter", "Hello from Maria")
                        .header("Authorization", token))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        String cvPath = jdbc.queryForObject("SELECT cv_storage_path FROM applications WHERE uuid = UUID_TO_BIN(?)",
                String.class, application);
        String admin = "Bearer " + tokenOf(login("admin", StandingUsers.PASSWORD).andExpect(status().isOk()));

        // Πρώτα απενεργοποίηση.
        mockMvc.perform(delete("/api/users/" + uuid).header("Authorization", admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UserInvalidState"));
        mockMvc.perform(put("/api/users/" + uuid + "/deactivate").header("Authorization", admin))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/users/" + uuid).header("Authorization", token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/users/" + uuid).header("Authorization", admin))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/users/" + uuid).header("Authorization", admin)).andExpect(status().isNotFound());
        mockMvc.perform(put("/api/users/" + uuid + "/activate").header("Authorization", admin))
                .andExpect(status().isNotFound());
        login(username, PASSWORD).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users?q=" + username).header("Authorization", admin))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/users?size=1000").header("Authorization", admin))
                .andExpect(jsonPath("$.content[*].uuid").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(uuid))));

        // Η αίτηση μένει στην εταιρεία, κλειστή, χωρίς όνομα, email, μήνυμα και βιογραφικό.
        String employer = "Bearer " + tokenOf(login("orbitpay", StandingUsers.PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(get("/api/applications/" + application).header("Authorization", employer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.candidate.uuid").value(uuid))
                .andExpect(jsonPath("$.candidate.fullName").doesNotExist())
                .andExpect(jsonPath("$.candidateEmail").doesNotExist())
                .andExpect(jsonPath("$.coverLetter").doesNotExist())
                .andExpect(jsonPath("$.cvFileName").doesNotExist())
                .andExpect(jsonPath("$.candidateTechnologies.length()").value(0))
                .andExpect(jsonPath("$.availableActions.length()").value(0));
        mockMvc.perform(get("/api/applications/" + application + "/cv").header("Authorization", employer))
                .andExpect(status().isNotFound());
        assertThat(java.nio.file.Files.exists(java.nio.file.Path.of("build/test-uploads").resolve(cvPath))).isFalse();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM user_details d JOIN users u ON u.id = d.user_id WHERE u.uuid = UUID_TO_BIN(?)""",
                Integer.class, uuid)).isZero();
        assertThat(jdbc.queryForObject("SELECT CONCAT(firstname, lastname) FROM users WHERE uuid = UUID_TO_BIN(?)",
                String.class, uuid)).isEmpty();

        // Το email και το username είναι πάλι ελεύθερα.
        register(username, email).andExpect(status().isCreated());
    }
}
