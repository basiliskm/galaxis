package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.authentication.AuthenticationService;
import gr.aueb.cf.galaxis.authentication.CustomUserDetailsService;
import gr.aueb.cf.galaxis.authentication.JwtService;
import gr.aueb.cf.galaxis.authentication.VerificationService;
import gr.aueb.cf.galaxis.dto.CategoryReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.security.CustomAccessDeniedHandler;
import gr.aueb.cf.galaxis.security.CustomAuthenticationEntryPoint;
import gr.aueb.cf.galaxis.security.SecurityConfiguration;
import gr.aueb.cf.galaxis.service.ChatEvents;
import gr.aueb.cf.galaxis.service.IApplicationService;
import gr.aueb.cf.galaxis.service.ICodeListService;
import gr.aueb.cf.galaxis.service.IJobPostingService;
import gr.aueb.cf.galaxis.service.ILookupService;
import gr.aueb.cf.galaxis.service.IUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import gr.aueb.cf.galaxis.authentication.GitHubUserService;
import gr.aueb.cf.galaxis.authentication.OAuthLoginService;
import gr.aueb.cf.galaxis.authentication.OAuthProviders;
import gr.aueb.cf.galaxis.authentication.OAuthRedirects;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = { UserRestController.class, LookupRestController.class, AuthRestController.class,
        JobPostingRestController.class, ApplicationRestController.class, CodeListRestController.class })
@Import({ SecurityConfiguration.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class,
        JwtService.class, Mapper.class })
@TestPropertySource(properties = {
        // Base64 του "a-test-key-that-is-at-least-32-bytes-long!"
        "app.security.secret-key=YS10ZXN0LWtleS10aGF0LWlzLWF0LWxlYXN0LTMyLWJ5dGVzLWxvbmch",
        "app.security.jwt-expiration=60000"
})
class SecurityRulesTest {
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;

    @MockitoBean private CustomUserDetailsService userDetailsService;
    @MockitoBean private IUserService userService;
    @MockitoBean private ILookupService lookupService;
    @MockitoBean private AuthenticationService authenticationService;
    @MockitoBean private VerificationService verificationService;
    // Google / GitHub: χωρίς κλειδιά, όπως σε ένα .env χωρίς GOOGLE_* / GITHUB_* (το mock δίνει κενή λίστα).
    @MockitoBean private OAuthProviders oauthProviders;
    @MockitoBean private OAuthLoginService oauthLoginService;
    @MockitoBean private GitHubUserService gitHubUserService;
    @MockitoBean private OAuthRedirects oauthRedirects;
    @MockitoBean private IJobPostingService jobPostingService;
    @MockitoBean private IApplicationService applicationService;
    @MockitoBean private ICodeListService codeListService;
    @MockitoBean private ChatEvents chatEvents;

    private final User admin = new User("admin", "admin@galaxis.local", "x", "System", "Administrator", Role.ADMIN);
    private final User candidate = new User("maria", "maria@example.com", "x", "Maria", "Papadopoulou", Role.CANDIDATE);
    private final User recruiter = new User("anna", "anna@acme.example", "x", "Anna", "Recruiter", Role.RECRUITER);

    @BeforeEach
    void setUp() {
        when(userDetailsService.loadUserByUuid(admin.getUuid().toString())).thenReturn(admin);
        when(userDetailsService.loadUserByUuid(candidate.getUuid().toString())).thenReturn(candidate);
        when(userDetailsService.loadUserByUuid(recruiter.getUuid().toString())).thenReturn(recruiter);
        when(userService.getUsers(any(), any(), any())).thenReturn(new PageDTO<>(List.of(), 0, 20, 0, 0));
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user.getUuid().toString(), user.getId(),
                user.getRoles().stream().map(CodeLists.ROLE::ucodeOf).toList());
    }

    // ανοιχτά

    @Test
    void theCodeListsAreOpenForTheRegistrationForm() throws Exception {
        mockMvc.perform(get("/api/code-lists/EMPLOYMENT_STATUS")).andExpect(status().isOk());
        mockMvc.perform(get("/api/code-lists/JOB_CATEGORY")).andExpect(status().isOk());
    }

    @Test
    void theLoginWithGoogleOrGitHubIsOpenBeforeAnyLogin() throws Exception {
        mockMvc.perform(get("/api/auth/providers")).andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/oauth/ticket").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theEmailCodeStepsAreOpen() throws Exception {
        mockMvc.perform(post("/api/auth/register/code").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/auth/verifications/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\": \"12345\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/password-reset/code").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"maria@example.com\"}"))
                .andExpect(status().isAccepted());
        mockMvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void categoriesAndCompaniesAreOpenForTheHomePage() throws Exception {
        mockMvc.perform(get("/api/categories")).andExpect(status().isOk());
        mockMvc.perform(get("/api/companies")).andExpect(status().isOk());
    }

    @Test
    void onlyAnAdminCreatesCategoriesAndCompanies() throws Exception {
        when(lookupService.createCategory(any())).thenReturn(new CategoryReadOnlyDTO(12L, "CAT_ROBOTICS", "Robotics", "Ρομποτική", null));
        String category = "{\"name\": \"Robotics\"}";

        mockMvc.perform(post("/api/categories")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/categories").header("Authorization", bearer(recruiter))
                        .contentType(MediaType.APPLICATION_JSON).content(category))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/companies").header("Authorization", bearer(candidate))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Acme\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/categories").header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(category))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Robotics"));
    }

    @Test
    void onlyAnAdminEditsTheLists() throws Exception {
        String value = "{\"description\": \"Volos\"}";

        mockMvc.perform(get("/api/code-lists")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/code-lists/CITY/values").header("Authorization", bearer(candidate)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/code-lists/CITY/values").header("Authorization", bearer(recruiter))
                        .contentType(MediaType.APPLICATION_JSON).content(value))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/code-lists/CITY/values/1/deactivate").header("Authorization", bearer(candidate)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/code-lists/CITY/order").header("Authorization", bearer(recruiter))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"valueIds\": [1]}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/code-lists/CITY/values/1").header("Authorization", bearer(candidate)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/code-lists").header("Authorization", bearer(admin))).andExpect(status().isOk());
        mockMvc.perform(get("/api/code-lists/CITY/values").header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/code-lists/CITY/values").header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(value))
                .andExpect(status().isCreated());
        mockMvc.perform(delete("/api/code-lists/CITY/values/1").header("Authorization", bearer(admin)))
                .andExpect(status().isNoContent());
    }

    // tokens και admin

    @Test
    void noTokenMeans401() throws Exception {
        mockMvc.perform(get("/api/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void aCandidateOrRecruiterCannotReachTheAdminRoutes() throws Exception {
        mockMvc.perform(get("/api/users").header("Authorization", bearer(candidate)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mockMvc.perform(get("/api/users").header("Authorization", bearer(recruiter)))
                .andExpect(status().isForbidden());
    }

    @Test
    void anAdminCanReachTheAdminRoutes() throws Exception {
        mockMvc.perform(get("/api/users").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void aGarbageTokenIsReportedAsInvalid() throws Exception {
        mockMvc.perform(get("/api/users").header("Authorization", "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void aDeactivatedUsersTokenStopsWorkingAtOnce() throws Exception {
        String token = bearer(admin);   // εκδόθηκε όσο ο λογαριασμός ήταν ενεργός
        admin.deactivate();

        mockMvc.perform(get("/api/users").header("Authorization", token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void logoutNeedsAToken() throws Exception {
        mockMvc.perform(post("/api/auth/logout")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/logout").header("Authorization", bearer(candidate)))
                .andExpect(status().isNoContent());
    }

    @Test
    void aTokenIssuedBeforeTheLogoutStopsWorking() throws Exception {
        String token = bearer(candidate);
        candidate.getCredential().revokeTokens(Instant.now().plusSeconds(2));

        mockMvc.perform(get("/api/auth/me").header("Authorization", token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));
    }

    @Test
    void aTokenIssuedAfterTheLogoutWorks() throws Exception {
        candidate.getCredential().revokeTokens(Instant.now().minusSeconds(5));

        mockMvc.perform(get("/api/auth/me").header("Authorization", bearer(candidate)))
                .andExpect(status().isOk());
    }

    @Test
    void meReturnsTheUserBehindTheToken() throws Exception {
        mockMvc.perform(get("/api/auth/me").header("Authorization", bearer(candidate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("maria@example.com"))
                .andExpect(jsonPath("$.type").value("CANDIDATE"))
                .andExpect(jsonPath("$.admin").value(false));
    }

    // αγγελίες

    private static final String JOB = """
            {"title": "Java developer", "description": "D", "categoryId": 1, "workMode": "REMOTE",
             "employmentType": "FULL_TIME", "experienceLevel": "MID", "openings": 1}
            """;

    @Test
    void everyLoggedInUserCanBrowseJobs() throws Exception {
        mockMvc.perform(get("/api/jobs").header("Authorization", bearer(candidate))).andExpect(status().isOk());
        mockMvc.perform(get("/api/jobs").header("Authorization", bearer(recruiter))).andExpect(status().isOk());
        mockMvc.perform(get("/api/jobs")).andExpect(status().isUnauthorized());
    }

    @Test
    void aCandidateCannotCreatePublishOrDeleteJobs() throws Exception {
        UUID job = UUID.randomUUID();
        mockMvc.perform(post("/api/jobs").header("Authorization", bearer(candidate))
                        .contentType(MediaType.APPLICATION_JSON).content(JOB))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/jobs/{uuid}/publish", job).header("Authorization", bearer(candidate)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/jobs/{uuid}", job).header("Authorization", bearer(candidate)))
                .andExpect(status().isForbidden());
    }

    @Test
    void anAdminDoesNotWriteJobPostings() throws Exception {
        mockMvc.perform(post("/api/jobs").header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(JOB))
                .andExpect(status().isForbidden());
    }

    @Test
    void aRecruiterCanCreateJobs() throws Exception {
        mockMvc.perform(post("/api/jobs").header("Authorization", bearer(recruiter))
                        .contentType(MediaType.APPLICATION_JSON).content(JOB))
                .andExpect(status().isCreated());
    }

    @Test
    void closingIsForRecruitersAndAdmins() throws Exception {
        UUID job = UUID.randomUUID();
        mockMvc.perform(post("/api/jobs/{uuid}/close", job).header("Authorization", bearer(candidate)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/jobs/{uuid}/close", job).header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/jobs/{uuid}/close", job).header("Authorization", bearer(recruiter)))
                .andExpect(status().isOk());
    }

    // αιτήσεις

    private static final MockMultipartFile CV = new MockMultipartFile("cv", "cv.pdf", "application/pdf", "%PDF-".getBytes());

    @Test
    void onlyACandidateApplies() throws Exception {
        UUID job = UUID.randomUUID();
        mockMvc.perform(multipart("/api/jobs/{uuid}/applications", job).file(CV).header("Authorization", bearer(candidate)))
                .andExpect(status().isCreated());
        mockMvc.perform(multipart("/api/jobs/{uuid}/applications", job).file(CV).header("Authorization", bearer(recruiter)))
                .andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/jobs/{uuid}/applications", job).file(CV).header("Authorization", bearer(admin)))
                .andExpect(status().isForbidden());
    }

    @Test
    void aPostingsApplicationsAndStatsAreForRecruiters() throws Exception {
        UUID job = UUID.randomUUID();
        for (String path : List.of("/api/jobs/{uuid}/applications", "/api/jobs/{uuid}/stats")) {
            mockMvc.perform(get(path, job).header("Authorization", bearer(candidate))).andExpect(status().isForbidden());
            mockMvc.perform(get(path, job).header("Authorization", bearer(admin))).andExpect(status().isForbidden());
            mockMvc.perform(get(path, job).header("Authorization", bearer(recruiter))).andExpect(status().isOk());
        }
    }

    @Test
    void myApplicationsAreACandidateList() throws Exception {
        mockMvc.perform(get("/api/applications/mine").header("Authorization", bearer(candidate)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/applications/mine").header("Authorization", bearer(recruiter)))
                .andExpect(status().isForbidden());
    }

    @Test
    void theAdminSeesNoApplicationsAndNoCvs() throws Exception {
        UUID application = UUID.randomUUID();
        mockMvc.perform(get("/api/applications/{uuid}", application).header("Authorization", bearer(admin)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/applications/{uuid}/cv", application).header("Authorization", bearer(admin)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/applications/{uuid}", application).header("Authorization", bearer(candidate)))
                .andExpect(status().isOk());
    }

    @Test
    void eachSideHasItsOwnActions() throws Exception {
        UUID application = UUID.randomUUID();
        for (String action : List.of("screen", "offer", "reject")) {
            mockMvc.perform(post("/api/applications/{uuid}/" + action, application)
                            .header("Authorization", bearer(candidate)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/applications/{uuid}/" + action, application)
                            .header("Authorization", bearer(recruiter)))
                    .andExpect(status().isOk());
        }
        for (String action : List.of("withdraw", "accept-offer", "decline-offer")) {
            mockMvc.perform(post("/api/applications/{uuid}/" + action, application)
                            .header("Authorization", bearer(recruiter)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/applications/{uuid}/" + action, application)
                            .header("Authorization", bearer(candidate)))
                    .andExpect(status().isOk());
        }
    }
}
