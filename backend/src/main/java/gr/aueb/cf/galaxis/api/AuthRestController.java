package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.authentication.AuthenticationService;
import gr.aueb.cf.galaxis.authentication.ClientInfo;
import gr.aueb.cf.galaxis.authentication.OAuthLoginService;
import gr.aueb.cf.galaxis.authentication.OAuthProviders;
import gr.aueb.cf.galaxis.authentication.VerificationService;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException;
import gr.aueb.cf.galaxis.dto.AuthenticationRequestDTO;
import gr.aueb.cf.galaxis.dto.AuthenticationResponseDTO;
import gr.aueb.cf.galaxis.dto.CandidateRegisterDTO;
import gr.aueb.cf.galaxis.dto.CandidateSignupDTO;
import gr.aueb.cf.galaxis.dto.EmployerRegisterDTO;
import gr.aueb.cf.galaxis.dto.EmployerSignupDTO;
import gr.aueb.cf.galaxis.dto.ErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.OAuthResultDTO;
import gr.aueb.cf.galaxis.dto.OAuthTicketDTO;
import gr.aueb.cf.galaxis.dto.PasswordResetDTO;
import gr.aueb.cf.galaxis.dto.PasswordResetStartDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.ValidationErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.VerificationCodeDTO;
import gr.aueb.cf.galaxis.dto.VerificationStartedDTO;
import gr.aueb.cf.galaxis.dto.VerificationTokenDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.service.ChatEvents;
import gr.aueb.cf.galaxis.service.IUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Registration with an email code, login, logout, "
        + "password reset and the current user")
public class AuthRestController {

    private final AuthenticationService authenticationService;
    private final IUserService userService;
    private final VerificationService verificationService;
    private final OAuthLoginService oauthLoginService;
    private final OAuthProviders oauthProviders;
    private final Mapper mapper;
    private final ChatEvents chatEvents;

    @Operation(summary = "Sign-up, step 1: check the details and email a 5-digit code",
            description = "Nothing is saved as a user yet.",
            responses = {
            @ApiResponse(responseCode = "202", description = "Code sent; type it in POST /api/auth/verifications/{id}"),
            @ApiResponse(responseCode = "400", description = "Invalid fields, or a value outside its list",
                    content = @Content(schema = @Schema(implementation = ValidationErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Username or email already registered",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "429", description = "VERIFICATION_TOO_MANY_REQUESTS: a code less than "
                    + "a minute ago, or 5 in the last hour",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/register/code")
    public ResponseEntity<VerificationStartedDTO> startRegistration(@Valid @RequestBody CandidateSignupDTO dto,
                                                                    HttpServletRequest request)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(userService.startCandidateSignup(dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Step 2 of sign-up and password reset: the code from the email",
            description = "The right code gives a one-time token for the password step, valid for 15 minutes.",
            responses = {
            @ApiResponse(responseCode = "200", description = "Right code: the token"),
            @ApiResponse(responseCode = "400", description = "VERIFICATION_CODE_INVALID (wrong code), "
                    + "VERIFICATION_BLOCKED (5 wrong codes) or VERIFICATION_EXPIRED: ask for a new code",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/verifications/{verificationId}")
    public ResponseEntity<VerificationTokenDTO> verify(@PathVariable UUID verificationId,
                                                       @Valid @RequestBody VerificationCodeDTO dto)
            throws VerificationException {
        return ResponseEntity.ok(verificationService.verify(verificationId, dto.code()));
    }

    @Operation(summary = "Sign-up, last step: the password, and the candidate is created",
            description = "Needs the token of the verified email. Log in afterwards.", responses = {
            @ApiResponse(responseCode = "201", description = "Candidate account created"),
            @ApiResponse(responseCode = "400", description = "Invalid fields, passwords that differ "
                    + "(field passwordConfirmed), or VERIFICATION_TOKEN_INVALID",
                    content = @Content(schema = @Schema(implementation = ValidationErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Username or email already registered",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping(path = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<UserReadOnlyDTO> register(@Valid @RequestBody CandidateRegisterDTO dto,
                                                    HttpServletRequest request)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(userService.registerCandidate(dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Sign-up, last step, with a CV: the same details plus a PDF that goes into the account",
            description = "multipart/form-data: the part data holds the same JSON as the plain sign-up "
                    + "(Content-Type application/json) and the optional part cv a PDF of at most 5 MB. "
                    + "The application form then offers that CV.", responses = {
            @ApiResponse(responseCode = "201", description = "Candidate account created, with the CV"),
            @ApiResponse(responseCode = "400", description = "Invalid fields, VERIFICATION_TOKEN_INVALID, "
                    + "or a CV that is not a PDF or is larger than 5 MB",
                    content = @Content(schema = @Schema(implementation = ValidationErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Username or email already registered",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping(path = "/register", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UserReadOnlyDTO> registerWithCv(@Valid @RequestPart("data") CandidateRegisterDTO dto,
                                                          @RequestPart(value = "cv", required = false) MultipartFile cv,
                                                          HttpServletRequest request)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(userService.registerCandidate(dto, cv, ClientInfo.of(request)));
    }

    @Operation(summary = "Employer sign-up, step 1: check the details and the company, email a 5-digit code",
            description = "A company is registered once, and its employer becomes its Head of HR. Further recruiters "
                    + "get their accounts from the Head of HR.", responses = {
            @ApiResponse(responseCode = "202", description = "Code sent; type it in POST /api/auth/verifications/{id}"),
            @ApiResponse(responseCode = "400", description = "Invalid fields (vatNumber: 9 digits with a valid "
                    + "check digit), or a city outside its list",
                    content = @Content(schema = @Schema(implementation = ValidationErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Username or email already registered, "
                    + "RegisteredCompanyAlreadyExists (the company is registered; ask its Head of HR) or "
                    + "CompanyAlreadyExists (the name belongs to a company with another tax number)",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/register/employer/code")
    public ResponseEntity<VerificationStartedDTO> startEmployerRegistration(@Valid @RequestBody EmployerSignupDTO dto,
                                                                            HttpServletRequest request)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(userService.startEmployerSignup(dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Employer sign-up, last step: the password; the employer and the company are created",
            responses = {
            @ApiResponse(responseCode = "201", description = "Employer created, active at once; company.hr is true"),
            @ApiResponse(responseCode = "400", description = "Invalid fields, passwords that differ, or "
                    + "VERIFICATION_TOKEN_INVALID",
                    content = @Content(schema = @Schema(implementation = ValidationErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Username, email or company name already registered",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/register/employer")
    public ResponseEntity<UserReadOnlyDTO> registerEmployer(@Valid @RequestBody EmployerRegisterDTO dto,
                                                            HttpServletRequest request)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(userService.registerEmployer(dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Forgot password, step 1: email a 5-digit code",
            description = "The answer is the same whether the email is registered or not; only an active "
                    + "account gets an email.", responses = {
            @ApiResponse(responseCode = "202", description = "Code sent if the account exists"),
            @ApiResponse(responseCode = "429", description = "VERIFICATION_TOO_MANY_REQUESTS",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/password-reset/code")
    public ResponseEntity<VerificationStartedDTO> startPasswordReset(@Valid @RequestBody PasswordResetStartDTO dto,
                                                                     HttpServletRequest request)
            throws VerificationException {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(authenticationService.startPasswordReset(dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Forgot password, last step: the new password",
            description = "Needs the token of the verified email. Every session is logged out and a lock "
                    + "is lifted; log in afterwards.", responses = {
            @ApiResponse(responseCode = "204", description = "Password changed"),
            @ApiResponse(responseCode = "400", description = "Invalid password, passwords that differ "
                    + "(field passwordConfirmed), or VERIFICATION_TOKEN_INVALID",
                    content = @Content(schema = @Schema(implementation = ValidationErrorResponseDTO.class)))
    })
    @PostMapping("/password-reset")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody PasswordResetDTO dto, HttpServletRequest request)
            throws VerificationException {
        authenticationService.resetPassword(dto, ClientInfo.of(request));
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Log in with username (or email) and password and receive a JWT", responses = {
            @ApiResponse(responseCode = "200", description = "Token and user"),
            @ApiResponse(responseCode = "401", description = "INVALID_CREDENTIALS (wrong username or password, "
                    + "or temporarily locked) or ACCOUNT_DISABLED (right password, inactive account)",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/login")
    public ResponseEntity<AuthenticationResponseDTO> login(@Valid @RequestBody AuthenticationRequestDTO dto,
                                                           HttpServletRequest request) {
        return ResponseEntity.ok(authenticationService.authenticate(dto, ClientInfo.of(request)));
    }

    @Operation(summary = "The outside services that are open for login: google, github",
            description = "Only those with a client id and secret on the server. The login itself starts in the "
                    + "browser at GET " + OAuthProviders.AUTHORIZATION_BASE + "/{provider}.",
            responses = @ApiResponse(responseCode = "200", description = "Provider names, possibly none"))
    @GetMapping("/providers")
    public ResponseEntity<List<String>> providers() {
        return ResponseEntity.ok(oauthProviders.enabled());
    }

    @Operation(summary = "After Google or GitHub: trade the one-time ticket for a login or the sign-up details",
            description = "A known user gets the JWT (login). A new email becomes a candidate at once, with the "
                    + "email as username, and gets the JWT too. With employer=true, or without a first and last "
                    + "name from the provider, it gets the details for the sign-up form and an identityToken, sent "
                    + "in place of the email code; the password is then optional.",
            responses = {
            @ApiResponse(responseCode = "200", description = "login, or signup"),
            @ApiResponse(responseCode = "400", description = "OAUTH_TICKET_INVALID: expired, used or unknown",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "401", description = "ACCOUNT_DISABLED",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/oauth/ticket")
    public ResponseEntity<OAuthResultDTO> oauthTicket(@Valid @RequestBody OAuthTicketDTO dto,
                                                      HttpServletRequest request) throws VerificationException {
        return ResponseEntity.ok(oauthLoginService.exchange(dto.ticket(), Boolean.TRUE.equals(dto.employer()),
                dto.language(), ClientInfo.of(request)));
    }

    @Operation(summary = "Log out: every token issued so far stops working",
            security = @SecurityRequirement(name = "Bearer Authentication"),
            responses = @ApiResponse(responseCode = "204", description = "Logged out"))
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal User user, HttpServletRequest request) {
        authenticationService.logout(user, ClientInfo.of(request));
        chatEvents.disconnect(user.getId());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "The logged-in user", security = @SecurityRequirement(name = "Bearer Authentication"))
    @GetMapping("/me")
    public ResponseEntity<UserReadOnlyDTO> me(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(mapper.mapToUserReadOnlyDTO(user));
    }
}
