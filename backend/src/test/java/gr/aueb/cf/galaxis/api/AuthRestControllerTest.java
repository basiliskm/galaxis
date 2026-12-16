package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.authentication.AuthenticationService;
import gr.aueb.cf.galaxis.authentication.ClientInfo;
import gr.aueb.cf.galaxis.authentication.CustomUserDetailsService;
import gr.aueb.cf.galaxis.authentication.JwtService;
import gr.aueb.cf.galaxis.authentication.VerificationService;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException.Reason;
import gr.aueb.cf.galaxis.dto.AuthenticationResponseDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.VerificationStartedDTO;
import gr.aueb.cf.galaxis.dto.VerificationTokenDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.service.ChatEvents;
import gr.aueb.cf.galaxis.service.IUserService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import gr.aueb.cf.galaxis.authentication.OAuthLoginService;
import gr.aueb.cf.galaxis.authentication.OAuthProviders;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthRestController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(Mapper.class)
class AuthRestControllerTest {
    @Autowired private MockMvc mockMvc;

    @MockitoBean private IUserService userService;
    @MockitoBean private AuthenticationService authenticationService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService userDetailsService;
    @MockitoBean private VerificationService verificationService;
    @MockitoBean private OAuthLoginService oauthLoginService;
    @MockitoBean private OAuthProviders oauthProviders;
    @MockitoBean private ChatEvents chatEvents;

    private static final String VALID_REGISTRATION = """
            {"username": "maria", "email": "maria@example.com", "password": "Secret#123",
             "confirmPassword": "Secret#123", "firstname": "Maria", "lastname": "Papadopoulou",
             "employmentStatusId": 1, "jobCategoryIds": [12, 3], "birthDate": "1990-05-01", "cityId": 60,
             "technologies": [{"technologyId": 90, "level": 9}], "verificationToken": "token-from-the-email-step"}
            """;

    private static final String VALID_SIGNUP = """
            {"username": "maria", "email": "maria@example.com", "firstname": "Maria", "lastname": "Papadopoulou",
             "employmentStatusId": 1, "jobCategoryIds": [12], "birthDate": "1990-05-01", "cityId": 60,
             "technologies": [{"technologyId": 90, "level": 6}], "language": "el"}
            """;

    private static final UUID VERIFICATION_ID = UUID.fromString("0b7e4f3a-0000-4000-8000-000000000009");

    private static final UserReadOnlyDTO MARIA = new UserReadOnlyDTO("8f6c1c1e-0000-4000-8000-000000000001",
            "maria", "maria@example.com", "Maria", "Papadopoulou", "CANDIDATE", false, true, "EMP_FULL_TIME", List.of("CAT_BACKEND"),
            null, null, List.of(), null, null, null, null, null, true, true);

    @Test
    void aSignupWithABirthDateInTheFutureIs400() throws Exception {
        mockMvc.perform(post("/api/auth/register/code").contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_SIGNUP.replace("\"1990-05-01\"", "\"2999-01-01\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.birthDate").exists());
        verifyNoInteractions(userService);
    }

    @Test
    void registerReturns201AndTheNewCandidate() throws Exception {
        when(userService.registerCandidate(any(), any())).thenReturn(MARIA);

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_REGISTRATION)
                        .header("User-Agent", "JUnit browser"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CANDIDATE"))
                .andExpect(jsonPath("$.admin").value(false))
                .andExpect(jsonPath("$.role").doesNotExist())
                .andExpect(jsonPath("$.username").value("maria"))
                .andExpect(jsonPath("$.password").doesNotExist());

        // Η IP και ο browser φτάνουν στο service, για τη γραμμή SIGNUP.
        ArgumentCaptor<ClientInfo> client = ArgumentCaptor.forClass(ClientInfo.class);
        verify(userService).registerCandidate(any(), client.capture());
        assertThat(client.getValue().ip()).isEqualTo("127.0.0.1");
        assertThat(client.getValue().userAgent()).isEqualTo("JUnit browser");
    }

    @Test
    void aRoleSentByTheClientIsIgnored() throws Exception {
        when(userService.registerCandidate(any(), any())).thenReturn(MARIA);
        String sneaky = VALID_REGISTRATION.replace("\"lastname\"", "\"role\": \"ADMIN\", \"lastname\"");

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(sneaky))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CANDIDATE"));
    }

    @Test
    void moreThanThreeSpecialtiesAreRefused() throws Exception {
        String four = """
                {"username": "maria_p", "email": "maria@example.com", "firstname": "Maria", "lastname": "P",
                 "employmentStatusId": 1, "jobCategoryIds": [1, 2, 3, 4], "language": "el"}
                """;

        mockMvc.perform(post("/api/auth/register/code").contentType(MediaType.APPLICATION_JSON).content(four))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.jobCategoryIds").exists());
        verify(userService, never()).startCandidateSignup(any(), any());
    }

    @Test
    void registerReportsEveryInvalidFieldByName() throws Exception {
        String invalid = """
                {"username": "no spaces!", "email": "not-an-email", "password": "weak", "firstname": "",
                 "lastname": "Papadopoulou"}
                """;

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.username").exists())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.errors.firstname").exists())
                // Το προφίλ του υποψηφίου είναι όλο προαιρετικό.
                .andExpect(jsonPath("$.errors.employmentStatusId").doesNotExist())
                .andExpect(jsonPath("$.errors.jobCategoryIds").doesNotExist())
                .andExpect(jsonPath("$.errors.technologies").doesNotExist());
        verify(userService, never()).registerCandidate(any(), any());
    }

    @Test
    void theTwoPasswordsMustBeTheSame() throws Exception {
        String different = VALID_REGISTRATION.replace("\"confirmPassword\": \"Secret#123\"",
                "\"confirmPassword\": \"Secret#124\"");

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(different))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.passwordConfirmed").exists())
                .andExpect(jsonPath("$.errors.passwordConfirmed").value("the two passwords must be the same"));
        verify(userService, never()).registerCandidate(any(), any());
    }

    @Test
    void registerWithoutTheEmailTokenIs400() throws Exception {
        String noToken = VALID_REGISTRATION.replace("\"verificationToken\": \"token-from-the-email-step\"",
                "\"verificationToken\": \"\"");

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(noToken))
                .andExpect(status().isBadRequest())
                // ούτε κωδικός του email ούτε Google / GitHub (docs/02 §23)
                .andExpect(jsonPath("$.errors.emailProven").exists());
    }

    @Test
    void anExpiredEmailTokenIs400WithItsCode() throws Exception {
        when(userService.registerCandidate(any(), any())).thenThrow(new VerificationException(Reason.TOKEN_INVALID));

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_REGISTRATION))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_TOKEN_INVALID"));
    }

    @Test
    void theSignupCodeStepIs202WithTheVerificationId() throws Exception {
        when(userService.startCandidateSignup(any(), any()))
                .thenReturn(new VerificationStartedDTO(VERIFICATION_ID, Instant.parse("2026-12-09T10:10:00Z"), 60));

        mockMvc.perform(post("/api/auth/register/code").contentType(MediaType.APPLICATION_JSON).content(VALID_SIGNUP))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.verificationId").value(VERIFICATION_ID.toString()))
                .andExpect(jsonPath("$.resendAfterSeconds").value(60))
                // Ο κωδικός φεύγει ΜΟΝΟ με email.
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    void tooManyCodesIs429() throws Exception {
        when(userService.startCandidateSignup(any(), any()))
                .thenThrow(new VerificationException(Reason.TOO_MANY_REQUESTS));

        mockMvc.perform(post("/api/auth/register/code").contentType(MediaType.APPLICATION_JSON).content(VALID_SIGNUP))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("VERIFICATION_TOO_MANY_REQUESTS"));
    }

    @Test
    void theRightCodeReturnsTheToken() throws Exception {
        when(verificationService.verify(VERIFICATION_ID, "12345")).thenReturn(new VerificationTokenDTO("one-time"));

        mockMvc.perform(post("/api/auth/verifications/" + VERIFICATION_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\": \"12345\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationToken").value("one-time"));
    }

    @Test
    void aWrongCodeIs400WithItsCode() throws Exception {
        when(verificationService.verify(eq(VERIFICATION_ID), any()))
                .thenThrow(new VerificationException(Reason.CODE_INVALID));

        mockMvc.perform(post("/api/auth/verifications/" + VERIFICATION_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\": \"54321\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_CODE_INVALID"));
    }

    @Test
    void aCodeThatIsNotFiveDigitsNeverReachesTheService() throws Exception {
        mockMvc.perform(post("/api/auth/verifications/" + VERIFICATION_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\": \"12a4\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.code").exists());
        verify(verificationService, never()).verify(any(), any());
    }

    @Test
    void thePasswordResetCodeStepIs202() throws Exception {
        when(authenticationService.startPasswordReset(any(), any()))
                .thenReturn(new VerificationStartedDTO(VERIFICATION_ID, Instant.parse("2026-12-09T10:10:00Z"), 60));

        mockMvc.perform(post("/api/auth/password-reset/code").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"maria@example.com\", \"language\": \"en\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.verificationId").value(VERIFICATION_ID.toString()));
    }

    @Test
    void theNewPasswordIs204() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"verificationToken": "one-time", "password": "Newer#456", "confirmPassword": "Newer#456"}
                                """))
                .andExpect(status().isNoContent());
        verify(authenticationService).resetPassword(any(), any());
    }

    @Test
    void aWeakNewPasswordIs400() throws Exception {
        mockMvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"verificationToken": "one-time", "password": "short", "confirmPassword": "short"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.password").exists());
        verify(authenticationService, never()).resetPassword(any(), any());
    }

    @Test
    void registerWithAnEmailInUseIs409() throws Exception {
        when(userService.registerCandidate(any(), any()))
                .thenThrow(new EntityAlreadyExistsException("Email", "Email maria@example.com is already registered"));

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_REGISTRATION))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EmailAlreadyExists"));
    }

    @Test
    void registerWithAUsernameInUseIs409() throws Exception {
        when(userService.registerCandidate(any(), any()))
                .thenThrow(new EntityAlreadyExistsException("Username", "Username maria is already taken"));

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(VALID_REGISTRATION))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UsernameAlreadyExists"));
    }

    @Test
    void loginReturnsTheToken() throws Exception {
        when(authenticationService.authenticate(any(), any()))
                .thenReturn(new AuthenticationResponseDTO("jwt-token", 10800, MARIA));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"maria\", \"password\": \"Secret#123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-token"))
                .andExpect(jsonPath("$.user.username").value("maria"));
    }

    @Test
    void aWrongPasswordIs401WithAMessageThatRevealsNothing() throws Exception {
        when(authenticationService.authenticate(any(), any())).thenThrow(new BadCredentialsException("Bad credentials"));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"maria\", \"password\": \"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.description")
                        .value("Wrong username or password, or the account is temporarily locked."));
    }

    @Test
    void anInactiveAccountIs401WithItsOwnCode() throws Exception {
        when(authenticationService.authenticate(any(), any())).thenThrow(new DisabledException("Account is not active"));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"maria\", \"password\": \"Secret#123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }
}
