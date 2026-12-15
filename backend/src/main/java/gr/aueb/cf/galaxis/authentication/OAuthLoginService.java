package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.core.exceptions.VerificationException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException.Reason;
import gr.aueb.cf.galaxis.dto.OAuthResultDTO;
import gr.aueb.cf.galaxis.dto.OAuthSignupDTO;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.UserIdentity;
import gr.aueb.cf.galaxis.repository.UserIdentityRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Σύνδεση με Google / GitHub (docs/02 §23). Ποιος είναι ο χρήστης, με αυτή τη σειρά:
 * <ol>
 *   <li>ο λογαριασμός του παρόχου είναι ήδη συνδεδεμένος → αυτός ο χρήστης·</li>
 *   <li>το επιβεβαιωμένο email του παρόχου είναι ήδη γραμμένο → ο λογαριασμός συνδέεται αυτόματα
 *   (απόφαση χρήστη: ο πάροχος έχει ήδη αποδείξει ότι το email είναι δικό του)·</li>
 *   <li>αλλιώς εγγραφή, με το email κλειδωμένο και χωρίς κωδικό στο email.</li>
 * </ol>
 * Χωρίς επιβεβαιωμένο email δεν συνεχίζουμε: δεν θα ξέραμε ποιος είναι.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OAuthLoginService {
    private final UserRepository userRepository;
    private final UserIdentityRepository identityRepository;
    private final OAuthTickets tickets;
    private final AuthenticationService authenticationService;
    private final ProviderSignup providerSignup;

    /** Το εισιτήριο για την οθόνη, ή κενό αν ο πάροχος δεν έδωσε επιβεβαιωμένο email. */
    @Transactional
    public Optional<String> resolve(ProviderProfile profile) {
        Optional<UserIdentity> linked = identityRepository.findByProviderAndSubject(profile.provider(),
                profile.subject());
        if (linked.isPresent()) {
            return Optional.of(tickets.issueLogin(linked.get().getUser().getId(), profile.provider()));
        }
        if (profile.email() == null) {
            log.warn("Login with {} without a verified email", profile.provider());
            return Optional.empty();
        }
        Optional<User> known = userRepository.findByDetailsEmail(profile.email());
        if (known.isEmpty()) {
            return Optional.of(tickets.issueSignup(profile));
        }
        User user = known.get();
        // Ο χρήστης έχει ήδη άλλον λογαριασμό του ίδιου παρόχου: μπαίνει, αλλά δεν τον αντικαθιστούμε.
        if (identityRepository.findByUserAndProvider(user, profile.provider()).isEmpty()) {
            identityRepository.save(new UserIdentity(user, profile.provider(), profile.subject(), profile.email()));
            log.info("Linked {} to user id={} by its verified email", profile.provider(), user.getId());
        }
        return Optional.of(tickets.issueLogin(user.getId(), profile.provider()));
    }

    // Νέο email: ο υποψήφιος μπαίνει αμέσως· ο εργοδότης, ή όποιος δεν έχει πλήρες όνομα, πάει στη φόρμα.
    public OAuthResultDTO exchange(String ticket, boolean asEmployer, String language, ClientInfo client)
            throws VerificationException {
        OAuthTickets.Ticket found = tickets.take(ticket)
                .orElseThrow(() -> new VerificationException(Reason.OAUTH_TICKET_INVALID));
        return switch (found) {
            case OAuthTickets.Login login -> new OAuthResultDTO(
                    authenticationService.loginWithProvider(login.userId(), login.provider(), client), null);
            case OAuthTickets.Signup signup -> {
                ProviderProfile profile = signup.profile();
                Optional<User> created = asEmployer ? Optional.empty()
                        : providerSignup.candidate(profile, language, client);
                if (created.isPresent()) {
                    yield new OAuthResultDTO(authenticationService.loginWithProvider(created.get().getId(),
                            profile.provider(), client), null);
                }
                // Νέο εισιτήριο: αυτό του URL δεν ξαναπιάνει.
                String identityToken = tickets.issueSignup(profile);
                yield new OAuthResultDTO(null, new OAuthSignupDTO(identityToken, profile.provider().registrationId(),
                        profile.email(), profile.firstname(), profile.lastname(), profile.githubUsername()));
            }
        };
    }

    /** Η εγγραφή με identityToken: το email πρέπει να είναι αυτό που επιβεβαίωσε ο πάροχος. */
    public ProviderProfile signupProfile(String identityToken, String email) throws VerificationException {
        return tickets.signup(identityToken)
                .map(OAuthTickets.Signup::profile)
                .filter(profile -> profile.email().equals(User.normalizeEmail(email)))
                .orElseThrow(() -> new VerificationException(Reason.OAUTH_TICKET_INVALID));
    }

    /** Ο νέος χρήστης γράφτηκε: ο λογαριασμός του παρόχου μπαίνει σε αυτόν, και το εισιτήριο γίνεται login. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void signedUp(String identityToken, ProviderProfile profile, User user) {
        identityRepository.save(new UserIdentity(user, profile.provider(), profile.subject(), profile.email()));
        tickets.signedUp(identityToken, user.getId(), profile.provider());
    }
}
