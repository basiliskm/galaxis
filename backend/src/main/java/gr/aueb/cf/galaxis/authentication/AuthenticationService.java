package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.core.exceptions.VerificationException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException.Reason;
import gr.aueb.cf.galaxis.dto.AuthenticationRequestDTO;
import gr.aueb.cf.galaxis.dto.AuthenticationResponseDTO;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.dto.EmailChangeDTO;
import gr.aueb.cf.galaxis.dto.EmailChangeStartDTO;
import gr.aueb.cf.galaxis.dto.PasswordChangeDTO;
import gr.aueb.cf.galaxis.dto.PasswordResetDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PasswordResetStartDTO;
import gr.aueb.cf.galaxis.dto.VerificationStartedDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.IdentityProvider;
import gr.aueb.cf.galaxis.model.LoginEvent;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.UserCredential;
import gr.aueb.cf.galaxis.model.VerificationCode;
import gr.aueb.cf.galaxis.model.VerificationPurpose;
import gr.aueb.cf.galaxis.repository.UserIdentityRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@Slf4j
public class AuthenticationService {
    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final UserIdentityRepository identityRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginHistory loginHistory;
    private final VerificationService verificationService;
    private final Mapper mapper;
    private final Clock clock;

    private final String dummyHash;

    public AuthenticationService(UserRepository userRepository, UserIdentityRepository identityRepository,
                                 PasswordEncoder passwordEncoder, JwtService jwtService, LoginHistory loginHistory,
                                 VerificationService verificationService, Mapper mapper, Clock clock) {
        this.userRepository = userRepository;
        this.identityRepository = identityRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginHistory = loginHistory;
        this.verificationService = verificationService;
        this.mapper = mapper;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("no-such-user-" + System.nanoTime());
    }

    @Transactional(noRollbackFor = AuthenticationException.class)
    public AuthenticationResponseDTO authenticate(AuthenticationRequestDTO dto, ClientInfo client) {
        Instant now = Instant.now(clock);
        Optional<User> found = findForLogin(dto.username());

        if (found.isEmpty()) {
            passwordEncoder.matches(dto.password(), dummyHash);
            loginHistory.record(null, LoginEvent.LOGIN_FAIL, client);
            throw invalidCredentials();
        }

        User user = found.get();
        UserCredential credential = user.getCredential();
        boolean passwordMatches = false;
        if (credential.hasPassword()) {
            passwordMatches = passwordEncoder.matches(dto.password(), credential.getPasswordHash());
        } else {
            // Χωρίς κωδικό δεν μπαίνει κανείς με κωδικό· ο έλεγχος κρατά τον ίδιο χρόνο.
            passwordEncoder.matches(dto.password(), dummyHash);
        }

        if (credential.isLockedAt(now)) {
            loginHistory.record(user, LoginEvent.LOGIN_FAIL, client);
            throw invalidCredentials();
        }
        if (!passwordMatches) {
            if (credential.recordFailedLogin(now, MAX_FAILED_ATTEMPTS, LOCK_DURATION)) {
                log.warn("Login locked for user id={} until {}", user.getId(), credential.getLockedUntil());
            }
            loginHistory.record(user, LoginEvent.LOGIN_FAIL, client);
            throw invalidCredentials();
        }
        if (!user.isEnabled()) {
            loginHistory.record(user, LoginEvent.LOGIN_FAIL, client);
            throw new DisabledException("Account is not active");
        }

        credential.recordSuccessfulLogin(now);
        loginHistory.record(user, LoginEvent.LOGIN_OK, client);
        return issue(user);
    }

    // Με Google / GitHub (OAuthLoginService): ο πάροχος απέδειξε ποιος είναι, άρα και ένα κλείδωμα από
    // λάθος κωδικούς λύνεται, όπως με ένα σωστό login. Ο ανενεργός λογαριασμός μένει έξω.
    @Transactional(noRollbackFor = AuthenticationException.class)
    public AuthenticationResponseDTO loginWithProvider(long userId, IdentityProvider provider, ClientInfo client) {
        Instant now = Instant.now(clock);
        User user = userRepository.findById(userId).orElseThrow(AuthenticationService::invalidCredentials);
        if (!user.isEnabled()) {
            loginHistory.record(user, LoginEvent.LOGIN_FAIL, client);
            throw new DisabledException("Account is not active");
        }
        user.getCredential().recordSuccessfulLogin(now);
        identityRepository.findByUserAndProvider(user, provider).ifPresent(identity -> identity.recordLogin(now));
        loginHistory.record(user, LoginEvent.LOGIN_OK, client);
        return issue(user);
    }

    private AuthenticationResponseDTO issue(User user) {
        List<String> roles = user.getRoles().stream().map(CodeLists.ROLE::ucodeOf).toList();
        // Ένα login στο ίδιο δευτερόλεπτο με μια αποσύνδεση ή αλλαγή κωδικού ξεκινά από το tokensValidAfter.
        Instant validAfter = user.getCredential().getTokensValidAfter();
        String token = jwtService.generateToken(user.getUuid().toString(), user.getId(), roles,
                validAfter == null ? Instant.now(clock) : validAfter);
        return new AuthenticationResponseDTO(token, jwtService.getExpirationMillis() / 1000,
                mapper.mapToUserReadOnlyDTO(user));
    }

    @Transactional
    public void logout(User principal, ClientInfo client) {
        User user = userRepository.findById(principal.getId()).orElseThrow();
        user.getCredential().revokeTokens(Instant.now(clock));
        loginHistory.record(user, LoginEvent.LOGOUT, client);
    }

    @Transactional(rollbackFor = VerificationException.class)
    public VerificationStartedDTO startPasswordReset(PasswordResetStartDTO dto, ClientInfo client)
            throws VerificationException {
        Optional<User> user = userRepository.findByDetailsEmail(User.normalizeEmail(dto.email()))
                .filter(User::isEnabled);
        return verificationService.issue(VerificationPurpose.PASSWORD_RESET, dto.email(), user.orElse(null),
                user.isPresent(), dto.language(), client);
    }

    @Transactional(rollbackFor = VerificationException.class)
    public void resetPassword(PasswordResetDTO dto, ClientInfo client) throws VerificationException {
        VerificationCode verification = verificationService.consume(dto.verificationToken(),
                VerificationPurpose.PASSWORD_RESET, null);
        User user = verification.getUser();
        if (user == null || !user.isEnabled()) {
            throw new VerificationException(Reason.TOKEN_INVALID);
        }

        user.getCredential().resetPassword(passwordEncoder.encode(dto.password()), Instant.now(clock));
        loginHistory.record(user, LoginEvent.PASSWORD_RESET, client);
        log.info("Password reset for user id={}", user.getId());
    }

    // Οι άλλες συσκευές αποσυνδέονται· αυτή παίρνει νέο token.
    @Transactional(rollbackFor = EntityInvalidArgumentException.class)
    public AuthenticationResponseDTO changePassword(User principal, PasswordChangeDTO dto, ClientInfo client)
            throws EntityInvalidArgumentException {
        User user = userRepository.findById(principal.getId()).orElseThrow();
        UserCredential credential = user.getCredential();
        // Ο πρώτος κωδικός ενός λογαριασμού από Google / GitHub δεν έχει τωρινό για να ζητηθεί.
        if (credential.hasPassword() && (dto.currentPassword() == null
                || !passwordEncoder.matches(dto.currentPassword(), credential.getPasswordHash()))) {
            throw new EntityInvalidArgumentException("CurrentPassword", "The current password is wrong");
        }
        credential.resetPassword(passwordEncoder.encode(dto.password()), Instant.now(clock));
        loginHistory.record(user, LoginEvent.PASSWORD_CHANGE, client);
        log.info("Password changed for user id={}", user.getId());

        List<String> roles = user.getRoles().stream().map(CodeLists.ROLE::ucodeOf).toList();
        String token = jwtService.generateToken(user.getUuid().toString(), user.getId(), roles,
                credential.getTokensValidAfter());
        return new AuthenticationResponseDTO(token, jwtService.getExpirationMillis() / 1000,
                mapper.mapToUserReadOnlyDTO(user));
    }

    // Ο κωδικός πηγαίνει στο νέο email· ένα email που υπάρχει ήδη απαντά αμέσως με 409.
    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, VerificationException.class })
    public VerificationStartedDTO startEmailChange(User principal, EmailChangeStartDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, VerificationException {
        User user = userRepository.findById(principal.getId()).orElseThrow();
        ensureEmailIsFree(dto.email());
        return verificationService.issue(VerificationPurpose.EMAIL_CHANGE, dto.email(), user, true, dto.language(),
                client);
    }

    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, VerificationException.class })
    public UserReadOnlyDTO changeEmail(User principal, EmailChangeDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, VerificationException {
        User user = userRepository.findById(principal.getId()).orElseThrow();
        VerificationCode verification = verificationService.consume(dto.verificationToken(),
                VerificationPurpose.EMAIL_CHANGE, null);
        if (verification.getUser() == null || !verification.getUser().getId().equals(user.getId())) {
            throw new VerificationException(Reason.TOKEN_INVALID);
        }
        ensureEmailIsFree(verification.getEmail());
        user.changeEmail(verification.getEmail());
        userRepository.saveAndFlush(user);
        loginHistory.record(user, LoginEvent.EMAIL_CHANGE, client);
        log.info("Email changed for user id={}", user.getId());
        return mapper.mapToUserReadOnlyDTO(user);
    }

    private void ensureEmailIsFree(String email) throws EntityAlreadyExistsException {
        if (userRepository.existsByDetailsEmail(User.normalizeEmail(email))) {
            throw new EntityAlreadyExistsException("Email", "Email " + email + " is already registered");
        }
    }

    private Optional<User> findForLogin(String usernameOrEmail) {
        return usernameOrEmail.contains("@")
                ? userRepository.findByDetailsEmail(User.normalizeEmail(usernameOrEmail))
                : userRepository.findByCredentialUsername(User.normalizeUsername(usernameOrEmail));
    }

    private static BadCredentialsException invalidCredentials() {
        return new BadCredentialsException("Bad credentials");
    }
}
