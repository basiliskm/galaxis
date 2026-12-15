package gr.aueb.cf.galaxis;

import com.jayway.jsonpath.JsonPath;
import gr.aueb.cf.galaxis.authentication.StandingUsers;
import org.junit.jupiter.api.BeforeEach;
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

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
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
@Import(IdentityFlowIntegrationTest.MailboxConfig.class)
@TestPropertySource(properties = {
        // Base64 του "a-test-key-that-is-at-least-32-bytes-long!"
        "app.security.secret-key=YS10ZXN0LWtleS10aGF0LWlzLWF0LWxlYXN0LTMyLWJ5dGVzLWxvbmch",
        "app.security.jwt-expiration=600000",
        "app.admin.email=",
        "app.admin.password=",
        "app.storage.upload-dir=build/test-uploads"
})
class EmployerSignupIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    private static final String PASSWORD = "Secret#123";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private IdentityFlowIntegrationTest.RecordingMailSender mailbox;

    private String admin;

    @BeforeEach
    void logInAsTheStandingAdmin() throws Exception {
        admin = "Bearer " + token("admin", StandingUsers.PASSWORD);
    }

    @Test
    void aNewCompanyIsActiveAtOnceAndItsEmployerIsItsHeadOfHr() throws Exception {
        String username = unique("eleni");
        String vat = vat();
        String company = "Orbit Labs " + username;

        register(username, company, vat)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("RECRUITER"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.company.name").value(company))
                .andExpect(jsonPath("$.company.hr").value(true));

        String employer = "Bearer " + token(username, PASSWORD);
        createJob(employer).andExpect(status().isCreated());
        assertThat(publicCompanies()).contains(company);
        assertThat(jdbc.queryForObject("""
                SELECT rp.is_hr FROM recruiter_profiles rp JOIN user_credentials c ON c.user_id = rp.user_id
                WHERE c.username = ?""", Integer.class, username)).isOne();
    }

    @Test
    void theSameTaxNumberStopsTheSignupAndTheHeadOfHrCreatesTheAccount() throws Exception {
        String vat = vat();
        String founder = unique("founder");
        long companyId = companyId(register(founder, "Nebula Soft " + founder, vat).andExpect(status().isCreated()));
        String hr = "Bearer " + token(founder, PASSWORD);

        requestCode(unique("joiner"), "any name", vat)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RegisteredCompanyAlreadyExists"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM companies WHERE vat_number = ?", Integer.class, vat))
                .isOne();

        String joiner = unique("joiner");
        String joinerUuid = JsonPath.read(createRecruiter(hr, companyId, joiner)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hr").value(false))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.registered").exists())
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        String recruiter = "Bearer " + token(joiner, PASSWORD);
        createJob(recruiter).andExpect(status().isCreated());

        // Μόνο ο Head of HR φτιάχνει recruiters· τη λίστα τη βλέπουν τα μέλη και ο admin.
        createRecruiter(recruiter, companyId, unique("third"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HeadOfHrNotAuthorized"));
        recruiters(recruiter, companyId).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].hr").value(true))
                .andExpect(jsonPath("$[1].email").value(joiner.toLowerCase() + "@example.com"));
        recruiters(admin, companyId).andExpect(status().isOk());
        recruiters("Bearer " + token("basiliskm", StandingUsers.PASSWORD), companyId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RecruitersNotAuthorized"));

        // Η εταιρεία κρατά πάντα έναν ενεργό Head of HR.
        String founderUuid = JsonPath.read(recruiters(hr, companyId).andReturn().getResponse().getContentAsString(),
                "$[0].uuid");
        mockMvc.perform(delete("/api/companies/%d/recruiters/%s/hr".formatted(companyId, founderUuid))
                        .header("Authorization", hr))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("HeadOfHrInvalidArgument"));
        mockMvc.perform(put("/api/users/%s/deactivate".formatted(founderUuid)).header("Authorization", admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("HeadOfHrInvalidArgument"));
        mockMvc.perform(put("/api/companies/%d/recruiters/%s/hr".formatted(companyId, joinerUuid))
                        .header("Authorization", hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hr").value(true));
        mockMvc.perform(delete("/api/companies/%d/recruiters/%s/hr".formatted(companyId, founderUuid))
                        .header("Authorization", recruiter))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hr").value(false));
        mockMvc.perform(get("/api/auth/me").header("Authorization", hr))
                .andExpect(jsonPath("$.company.hr").value(false));
        createRecruiter(hr, companyId, unique("fourth")).andExpect(status().isForbidden());
    }

    @Test
    void anOldCompanyWithoutTaxNumberIsAlreadyRegisteredAndAnotherTaxNumberIsRefused() throws Exception {
        String name = "Legacy Co " + UUID.randomUUID().toString().substring(0, 6);
        jdbc.update("INSERT INTO companies (name) VALUES (?)", name);

        requestCode(unique("legacy"), "  " + name.toUpperCase() + "  ", vat())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RegisteredCompanyAlreadyExists"));

        String other = "Taken Co " + UUID.randomUUID().toString().substring(0, 6);
        register(unique("first"), other, vat()).andExpect(status().isCreated());
        requestCode(unique("second"), other, vat())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CompanyAlreadyExists"));
    }

    @Test
    void theFirstRecruiterTheAdminCreatesForACompanyIsItsHeadOfHr() throws Exception {
        String name = "Galaxy " + unique("co");
        long companyId = ((Number) JsonPath.read(mockMvc.perform(post("/api/companies").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\", \"vatNumber\": \"%s\"}".formatted(name, vat())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();

        adminCreatesRecruiter(companyId, unique("first")).andExpect(jsonPath("$.company.hr").value(true));
        adminCreatesRecruiter(companyId, unique("second")).andExpect(jsonPath("$.company.hr").value(false));
    }

    @Test
    void aWrongTaxNumberOrCityIsAFieldError() throws Exception {
        String valid = vat();
        String wrong = valid.substring(0, 8) + (char) ('0' + (valid.charAt(8) - '0' + 1) % 10);
        requestCode(unique("bad"), "Bad Vat Co", wrong)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.vatNumber").exists());
        requestCode(unique("bad"), "Bad Vat Co", "12345")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.vatNumber").exists());

        mockMvc.perform(post("/api/auth/register/employer/code").contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson(unique("city"), "City Co", valid, valueId("EMP_FULL_TIME"))))
                .andExpect(status().isBadRequest());
    }

    // οθόνη admin: αναζήτηση και δικαίωμα admin

    @Test
    void theAdminFindsAUserAndGivesAndTakesTheAdminRight() throws Exception {
        String username = unique("sofia");
        register(username, "Nova " + username, vat()).andExpect(status().isCreated());
        String user = "Bearer " + token(username, PASSWORD);

        String found = users("q=" + username.toUpperCase()).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andReturn().getResponse().getContentAsString();
        String uuid = JsonPath.read(found, "$.content[0].uuid");
        users("role=RECRUITER&q=" + username + "@example").andExpect(jsonPath("$.totalElements").value(1));
        users("role=CANDIDATE&q=" + username).andExpect(jsonPath("$.totalElements").value(0));
        users("q=Eleni Markou").andExpect(jsonPath("$.content[*].username").value(org.hamcrest.Matchers.hasItem(username)));
        users("q=%25").andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/users").header("Authorization", user)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/users/" + uuid + "/admin").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.admin").value(true))
                .andExpect(jsonPath("$.type").value("RECRUITER"));
        mockMvc.perform(get("/api/users").header("Authorization", user)).andExpect(status().isOk());

        String adminUuid = JsonPath.read(mockMvc.perform(get("/api/auth/me").header("Authorization", admin))
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        mockMvc.perform(delete("/api/users/" + adminUuid + "/admin").header("Authorization", user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AdminInvalidArgument"));
        mockMvc.perform(delete("/api/users/" + uuid + "/admin").header("Authorization", user))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AdminInvalidArgument"));

        mockMvc.perform(delete("/api/users/" + uuid + "/admin").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.admin").value(false));
        mockMvc.perform(get("/api/users").header("Authorization", user)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/users/" + UUID.randomUUID() + "/admin").header("Authorization", admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void aDeletedRecruiterLeavesTheJobWithTheCompanyWithoutAName() throws Exception {
        String founder = unique("founder");
        long companyId = companyId(register(founder, "Quasar " + founder, vat()).andExpect(status().isCreated()));
        String hr = "Bearer " + token(founder, PASSWORD);
        String joiner = unique("joiner");
        String joinerUuid = JsonPath.read(createRecruiter(hr, companyId, joiner).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.uuid");
        String job = JsonPath.read(createJob("Bearer " + token(joiner, PASSWORD)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.uuid");

        mockMvc.perform(put("/api/users/" + joinerUuid + "/deactivate").header("Authorization", admin))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/users/" + joinerUuid).header("Authorization", admin))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/jobs/" + job).header("Authorization", hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdBy.uuid").value(joinerUuid))
                .andExpect(jsonPath("$.createdBy.fullName").doesNotExist());
        recruiters(hr, companyId).andExpect(jsonPath("$.length()").value(1));
    }

    private ResultActions users(String query) throws Exception {
        return mockMvc.perform(get("/api/users?" + query).header("Authorization", admin));
    }

    // βοηθητικά

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    // Ένα τυχαίο, έγκυρο ΑΦΜ.
    static String vat() {
        while (true) {
            StringBuilder digits = new StringBuilder("0");
            for (int i = 0; i < 7; i++) {
                digits.append(ThreadLocalRandom.current().nextInt(10));
            }
            int sum = 0;
            for (int i = 0; i < 8; i++) {
                sum += (digits.charAt(i) - '0') << (8 - i);
            }
            int check = sum % 11;
            if (check < 10) {
                return digits.append(check).toString();
            }
        }
    }

    // το προφίλ της εταιρείας

    @Test
    void theEmployerFillsInTheProfileOfTheirCompany() throws Exception {
        String username = unique("katerina");
        String vat = vat();
        long id = companyId(register(username, "Nebula Soft " + username, vat).andExpect(status().isCreated()));
        String employer = "Bearer " + token(username, PASSWORD);

        mockMvc.perform(get("/api/companies/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.editable").value(false))
                .andExpect(jsonPath("$.manageRecruiters").value(false));
        mockMvc.perform(get("/api/companies/" + id).header("Authorization", employer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.manageRecruiters").value(true));

        update(employer, id, profileJson("Nebula Soft " + username, vat, "SIZE_11_50",
                List.of("SEC_SOFTWARE", "SEC_FINTECH"), List.of("CITY_THESSALONIKI", "CITY_ATHENS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mission").value("Tools for developers"))
                .andExpect(jsonPath("$.size.ucode").value("SIZE_11_50"))
                .andExpect(jsonPath("$.sectors[*].ucode").value(org.hamcrest.Matchers.contains("SEC_SOFTWARE", "SEC_FINTECH")))
                // η έδρα (Αθήνα) δεν γράφεται δεύτερη φορά στα γραφεία
                .andExpect(jsonPath("$.offices[*].ucode").value(org.hamcrest.Matchers.contains("CITY_THESSALONIKI")));

        update(employer, id, profileJson("Nebula Soft " + username, vat(), null, List.of(), List.of()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VatNumberInvalidArgument"));

        mockMvc.perform(get("/api/companies/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sectors.length()").value(2));
        String companies = mockMvc.perform(get("/api/companies")).andReturn().getResponse().getContentAsString();
        List<Integer> cityIds = JsonPath.read(companies, "$[?(@.id == " + id + ")].cityIds[*]");
        assertThat(cityIds).containsExactly((int) valueId("CITY_ATHENS"), (int) valueId("CITY_THESSALONIKI"));
    }

    @Test
    void onlyTheRecruitersOfTheCompanyAndAdminsEditIt() throws Exception {
        String owner = unique("ioanna");
        String vat = vat();
        long id = companyId(register(owner, "Comet Data " + owner, vat).andExpect(status().isCreated()));

        String member = unique("petros");
        createRecruiter("Bearer " + token(owner, PASSWORD), id, member).andExpect(status().isCreated());
        String stranger = unique("dimitra");
        register(stranger, "Quasar " + stranger, vat()).andExpect(status().isCreated());

        String body = profileJson("Comet Data " + owner, vat, null, List.of(), List.of());
        update("Bearer " + token(stranger, PASSWORD), id, body).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CompanyNotAuthorized"));
        update("Bearer " + token("basiliskm", StandingUsers.PASSWORD), id, body).andExpect(status().isForbidden());
        update("Bearer " + token(member, PASSWORD), id, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.manageRecruiters").value(false));
        update("Bearer " + token(owner, PASSWORD), id, body).andExpect(status().isOk());
    }

    @Test
    void theAdminChangesTheTaxNumberAndTheRulesHold() throws Exception {
        String username = unique("alexis");
        long id = companyId(register(username, "Pulsar " + username, vat()).andExpect(status().isCreated()));
        String other = unique("sofia");
        String takenVat = vat();
        register(other, "Andromeda " + other, takenVat).andExpect(status().isCreated());

        String newVat = vat();
        update(admin, id, profileJson("Pulsar " + username, newVat, null, List.of(), List.of()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vatNumber").value(newVat));
        update(admin, id, profileJson("Pulsar " + username, takenVat, null, List.of(), List.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VatNumberAlreadyExists"));
        update(admin, id, profileJson("Andromeda " + other, newVat, null, List.of(), List.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CompanyAlreadyExists"));
        update(admin, id, profileJson("Pulsar " + username, newVat, "CITY_PATRAS", List.of(), List.of()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SizeInvalidArgument"));
        update(admin, id, profileJson("Pulsar " + username, newVat, null,
                List.of("SEC_SOFTWARE", "SEC_ECOMMERCE", "SEC_FINTECH", "SEC_HEALTH", "SEC_GAMING", "SEC_MEDIA"), List.of()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sectorIds").exists());
    }

    @Test
    void aNewCompanyOfTheAdminNeedsATaxNumber() throws Exception {
        String name = "Galileo " + unique("co");
        mockMvc.perform(post("/api/companies").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\"}".formatted(name)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.vatNumber").exists());
        String vat = vat();
        mockMvc.perform(post("/api/companies").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\", \"vatNumber\": \"%s\", \"cityId\": %d}"
                                .formatted(name, vat, valueId("CITY_PATRAS"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cityIds[0]").value((int) valueId("CITY_PATRAS")));
        mockMvc.perform(post("/api/companies").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s 2\", \"vatNumber\": \"%s\"}".formatted(name, vat)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VatNumberAlreadyExists"));
    }

    // εικόνες: avatar και λογότυπο

    private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R' };

    @Test
    void theEmployerUploadsALogoThatEveryoneSeesAndTheOldOneIsDeleted() throws Exception {
        String username = unique("sofia");
        long id = companyId(register(username, "Comet Apps " + username, vat()).andExpect(status().isCreated()));
        String employer = "Bearer " + token(username, PASSWORD);

        String first = JsonPath.read(upload("/api/companies/" + id + "/logo", employer, PNG, "logo.png")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.logo");
        assertThat(first).matches("[0-9a-f-]{36}\\.png");
        mockMvc.perform(get("/api/images/" + first))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentType("image/png"));

        String second = JsonPath.read(upload("/api/companies/" + id + "/logo", employer, PNG, "new.png")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.logo");
        assertThat(second).isNotEqualTo(first);
        mockMvc.perform(get("/api/images/" + first)).andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/companies/" + id + "/logo").header("Authorization", employer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.logo").doesNotExist());
        mockMvc.perform(get("/api/images/" + second)).andExpect(status().isNotFound());

        String stranger = "Bearer " + token("stef", StandingUsers.PASSWORD);
        upload("/api/companies/" + id + "/logo", stranger, PNG, "logo.png").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CompanyNotAuthorized"));
    }

    @Test
    void aUserChangesTheirAvatarAndOnlyRealImagesPass() throws Exception {
        String username = unique("petros");
        register(username, "Quasar " + username, vat()).andExpect(status().isCreated());
        String user = "Bearer " + token(username, PASSWORD);

        upload("/api/account/avatar", user, "%PDF-1.7 not an image".getBytes(), "me.png")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AvatarInvalidArgument"));
        upload("/api/account/avatar", user, new byte[2 * 1024 * 1024 + 1], "big.png")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AvatarInvalidArgument"));

        String avatar = JsonPath.read(upload("/api/account/avatar", user, PNG, "me.png")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.avatar");
        mockMvc.perform(get("/api/auth/me").header("Authorization", user))
                .andExpect(jsonPath("$.avatar").value(avatar));
        mockMvc.perform(get("/api/images/..%2F..%2Fbuild.gradle")).andExpect(status().is4xxClientError());
        mockMvc.perform(get("/api/images/build.gradle")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/account/avatar").header("Authorization", user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatar").doesNotExist());
        upload("/api/account/avatar", null, PNG, "me.png").andExpect(status().isUnauthorized());
    }

    @Test
    void aCandidateUploadsAndRemovesAPhotoToo() throws Exception {
        String candidate = "Bearer " + token("stef", StandingUsers.PASSWORD);

        upload("/api/account/avatar", candidate, PNG, "me.png")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatar").isNotEmpty());
        mockMvc.perform(delete("/api/account/avatar").header("Authorization", candidate))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatar").doesNotExist());
    }

    // ο λογαριασμός μου: στοιχεία, κωδικός πρόσβασης, email

    @Test
    void aCandidateChangesNameStatusAndSpecialtiesAndAnEmployerOnlyTheName() throws Exception {
        String candidate = "Bearer " + token("stef", StandingUsers.PASSWORD);
        account(candidate, "Stefania", "Pappa", valueId("EMP_FREELANCER"), List.of("CAT_FRONTEND", "CAT_DEVOPS_CLOUD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstname").value("Stefania"))
                .andExpect(jsonPath("$.employmentStatus").value("EMP_FREELANCER"))
                .andExpect(jsonPath("$.jobCategories").value(org.hamcrest.Matchers.containsInAnyOrder("CAT_FRONTEND", "CAT_DEVOPS_CLOUD")));
        account(candidate, "Stefania", "Pappa", null, List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employmentStatus").doesNotExist())
                .andExpect(jsonPath("$.jobCategories").isEmpty());
        account(candidate, "Stefania", "Pappa", valueId("EMP_FREELANCER"),
                List.of("CAT_FRONTEND", "CAT_DEVOPS_CLOUD", "CAT_BACKEND", "CAT_MOBILE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.jobCategoryIds").exists());
        account(candidate, "Stefania", "Pappa", valueId("CITY_ATHENS"), List.of("CAT_FRONTEND"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EmploymentStatusInvalidArgument"));
        account(candidate, " ", "Pappa", valueId("EMP_FREELANCER"), List.of("CAT_FRONTEND"))
                .andExpect(status().isBadRequest());

        String username = unique("dimitra");
        register(username, "Pulsar " + username, vat()).andExpect(status().isCreated());
        account("Bearer " + token(username, PASSWORD), "Dimitra", "Kosta", null, List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastname").value("Kosta"))
                .andExpect(jsonPath("$.jobCategories").isEmpty());
    }

    @Test
    void aNewPasswordLogsOutTheOtherSessionsButNotThisOne() throws Exception {
        String username = unique("giorgos");
        register(username, "Zenith " + username, vat()).andExpect(status().isCreated());
        String other = "Bearer " + token(username, PASSWORD);
        String mine = "Bearer " + token(username, PASSWORD);

        password(mine, "Wrong#123", "Newer#1234").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CurrentPasswordInvalidArgument"));
        password(mine, PASSWORD, "weak").andExpect(status().isBadRequest());
        String fresh = "Bearer " + JsonPath.read(password(mine, PASSWORD, "Newer#1234").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.token");

        mockMvc.perform(get("/api/auth/me").header("Authorization", other)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").header("Authorization", fresh)).andExpect(status().isOk());
        token(username, "Newer#1234");
    }

    @Test
    void theNewEmailIsConfirmedWithACodeSentToIt() throws Exception {
        String username = unique("anna");
        register(username, "Vega " + username, vat()).andExpect(status().isCreated());
        String user = "Bearer " + token(username, PASSWORD);

        startEmail(user, "stef@example.com").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EmailAlreadyExists"));

        String address = username + ".new@example.com";
        String started = startEmail(user, address).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        IdentityFlowIntegrationTest.Mail mail = mailbox.next(address, Duration.ofSeconds(10));
        assertThat(mail).as("the code goes to the new email").isNotNull();
        Matcher digits = Pattern.compile("[0-9]{5}").matcher(mail.text());
        assertThat(digits.find()).isTrue();
        String verified = mockMvc.perform(post("/api/auth/verifications/" + JsonPath.read(started, "$.verificationId"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"%s\"}".formatted(digits.group())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String body = "{\"verificationToken\": \"%s\"}".formatted((String) JsonPath.read(verified, "$.verificationToken"));

        String stranger = "Bearer " + token("stef", StandingUsers.PASSWORD);
        mockMvc.perform(put("/api/account/email").header("Authorization", stranger)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_TOKEN_INVALID"));
        // η απόπειρα του ξένου αναιρείται· ο κωδικός μένει του κατόχου του, για μία χρήση
        mockMvc.perform(put("/api/account/email").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(address.toLowerCase()));
        mockMvc.perform(put("/api/account/email").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        String second = startEmailAndVerify(user, username + ".other@example.com");
        mockMvc.perform(put("/api/account/email").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content(second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(username.toLowerCase() + ".other@example.com"));
        token(username.toLowerCase() + ".other@example.com", PASSWORD);
    }

    private String startEmailAndVerify(String token, String address) throws Exception {
        String started = startEmail(token, address).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        Matcher digits = Pattern.compile("[0-9]{5}").matcher(mailbox.next(address, Duration.ofSeconds(10)).text());
        assertThat(digits.find()).isTrue();
        String verified = mockMvc.perform(post("/api/auth/verifications/" + JsonPath.read(started, "$.verificationId"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"%s\"}".formatted(digits.group())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "{\"verificationToken\": \"%s\"}".formatted((String) JsonPath.read(verified, "$.verificationToken"));
    }

    private ResultActions account(String token, String first, String last, Long statusId, List<String> categories)
            throws Exception {
        String ids = String.join(", ", categories.stream().map(ucode -> String.valueOf(valueId(ucode))).toList());
        return mockMvc.perform(put("/api/account").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"firstname": "%s", "lastname": "%s", "employmentStatusId": %s, "jobCategoryIds": [%s],
                         "birthDate": "1990-05-01", "cityId": %d, "technologies": [{"technologyId": %d, "level": 6}]}
                        """.formatted(first, last, statusId, ids, valueId("CITY_ATHENS"), valueId("TECH_JAVA"))));
    }

    private ResultActions password(String token, String current, String next) throws Exception {
        return mockMvc.perform(put("/api/account/password").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\": \"%s\", \"password\": \"%s\", \"confirmPassword\": \"%s\"}"
                        .formatted(current, next, next)));
    }

    private ResultActions startEmail(String token, String address) throws Exception {
        return mockMvc.perform(post("/api/account/email/code").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"%s\", \"language\": \"en\"}".formatted(address)));
    }

    private ResultActions upload(String url, String token, byte[] bytes, String name) throws Exception {
        var request = multipart(org.springframework.http.HttpMethod.PUT, url)
                .file(new org.springframework.mock.web.MockMultipartFile("file", name, "image/png", bytes));
        if (token != null) {
            request.header("Authorization", token);
        }
        return mockMvc.perform(request);
    }

    private long companyId(ResultActions registered) throws Exception {
        return ((Number) JsonPath.read(registered.andReturn().getResponse().getContentAsString(), "$.company.id"))
                .longValue();
    }

    private String profileJson(String name, String vat, String size, List<String> sectors, List<String> offices) {
        String sectorIds = String.join(", ", sectors.stream().map(ucode -> String.valueOf(valueId(ucode))).toList());
        String officeIds = String.join(", ", offices.stream().map(ucode -> String.valueOf(valueId(ucode))).toList());
        return """
                {"name": "%s", "vatNumber": "%s", "description": "Developer tools", "mission": "Tools for developers",
                 "website": "https://example.com", "email": "hello@example.com", "phone": "+30 210 0000000",
                 "address": "Panepistimiou 1", "cityId": %d, "sizeId": %s, "sectorIds": [%s], "officeCityIds": [%s],
                 "technologyIds": [%d]}
                """.formatted(name, vat, valueId("CITY_ATHENS"), size == null ? "null" : valueId(size), sectorIds,
                officeIds, valueId("TECH_JAVA"));
    }

    private ResultActions update(String token, long id, String body) throws Exception {
        return mockMvc.perform(put("/api/companies/" + id).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long valueId(String ucode) {
        return jdbc.queryForObject("SELECT id FROM code_list_values WHERE ucode = ?", Long.class, ucode);
    }

    private String signupJson(String username, String company, String vat, long cityId) {
        return """
                {"username": "%s", "email": "%s@example.com", "firstname": "Eleni", "lastname": "Markou",
                 "companyName": "%s", "vatNumber": "%s", "cityId": %d, "website": "https://example.com",
                 "language": "en"}
                """.formatted(username, username, company, vat, cityId);
    }

    private ResultActions requestCode(String username, String company, String vat) throws Exception {
        return mockMvc.perform(post("/api/auth/register/employer/code").contentType(MediaType.APPLICATION_JSON)
                .content(signupJson(username, company, vat, valueId("CITY_ATHENS"))));
    }

    private ResultActions register(String username, String company, String vat) throws Exception {
        String started = requestCode(username, company, vat).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String email = username.toLowerCase() + "@example.com";
        IdentityFlowIntegrationTest.Mail mail = mailbox.next(email, Duration.ofSeconds(10));
        assertThat(mail).as("the email with the code").isNotNull();
        Matcher digits = Pattern.compile("[0-9]{5}").matcher(mail.text());
        assertThat(digits.find()).isTrue();
        String verified = mockMvc.perform(post("/api/auth/verifications/" + JsonPath.read(started, "$.verificationId"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\": \"%s\"}".formatted(digits.group())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String body = """
                {"username": "%s", "email": "%s@example.com", "password": "%s", "confirmPassword": "%s",
                 "firstname": "Eleni", "lastname": "Markou", "companyName": "%s", "vatNumber": "%s", "cityId": %d,
                 "website": "", "verificationToken": "%s", "language": "en"}
                """.formatted(username, username, PASSWORD, PASSWORD, company, vat, valueId("CITY_ATHENS"),
                JsonPath.read(verified, "$.verificationToken"));
        return mockMvc.perform(post("/api/auth/register/employer").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String token(String username, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"%s\", \"password\": \"%s\"}".formatted(username, password)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private ResultActions createJob(String token) throws Exception {
        return mockMvc.perform(post("/api/jobs").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "Backend Developer", "description": "Java and Spring", "categoryId": %d,
                         "cityId": %d, "workMode": "HYBRID", "employmentType": "FULL_TIME",
                         "experienceLevel": "MID", "openings": 1}
                        """.formatted(valueId("CAT_BACKEND"), valueId("CITY_ATHENS"))));
    }

    private ResultActions createRecruiter(String token, long companyId, String username) throws Exception {
        return mockMvc.perform(post("/api/companies/%d/recruiters".formatted(companyId)).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"username": "%s", "email": "%s@example.com", "password": "%s",
                         "firstname": "Petros", "lastname": "Nikou"}
                        """.formatted(username, username, PASSWORD)));
    }

    private ResultActions adminCreatesRecruiter(long companyId, String username) throws Exception {
        return mockMvc.perform(post("/api/users/recruiters").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"username": "%s", "email": "%s@example.com", "password": "%s",
                         "firstname": "Petros", "lastname": "Nikou", "companyId": %d}
                        """.formatted(username, username, PASSWORD, companyId)))
                .andExpect(status().isCreated());
    }

    private ResultActions recruiters(String token, long companyId) throws Exception {
        return mockMvc.perform(get("/api/companies/%d/recruiters".formatted(companyId)).header("Authorization", token));
    }

    private List<String> publicCompanies() throws Exception {
        return JsonPath.read(mockMvc.perform(get("/api/companies")).andReturn().getResponse().getContentAsString(),
                "$[*].name");
    }
}
