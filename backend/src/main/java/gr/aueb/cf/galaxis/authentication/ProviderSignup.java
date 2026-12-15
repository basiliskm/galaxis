package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.model.LoginEvent;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.UserIdentity;
import gr.aueb.cf.galaxis.repository.UserIdentityRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import gr.aueb.cf.galaxis.service.ProfilePhotoWanted;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

// Εγγραφή υποψηφίου με Google / GitHub χωρίς φόρμα (αίτημα χρήστη 14/12): username = το email, όλα τα
// υπόλοιπα του προφίλ συμπληρώνονται αργότερα από τον λογαριασμό.
@Service
@RequiredArgsConstructor
@Slf4j
public class ProviderSignup {
    private final UserRepository userRepository;
    private final UserIdentityRepository identityRepository;
    private final LoginHistory loginHistory;
    private final ApplicationEventPublisher events;

    /** Ο νέος υποψήφιος, ή κενό όταν χρειάζεται η φόρμα (λείπει όνομα ή επώνυμο). */
    @Transactional
    public Optional<User> candidate(ProviderProfile profile, String language, ClientInfo client) {
        String email = profile.email();
        String firstname = name(profile.firstname());
        String lastname = name(profile.lastname());
        if (email == null || firstname == null || lastname == null
                || userRepository.existsByDetailsEmail(email) || userRepository.existsByCredentialUsername(email)) {
            return Optional.empty();
        }
        // Χωρίς κωδικό: ο χρήστης ορίζει τον πρώτο του από τον λογαριασμό.
        User user = new User(email, email, null, firstname, lastname, Role.CANDIDATE);
        user.changeGithubUsername(profile.githubUsername());
        user = userRepository.save(user);
        identityRepository.save(new UserIdentity(user, profile.provider(), profile.subject(), email));
        loginHistory.record(user, LoginEvent.SIGNUP, client);
        events.publishEvent(new ProfilePhotoWanted(user.getUuid(), email, profile.pictureUrl()));
        events.publishEvent(new CandidateRegistered(user.getUuid(), email, firstname, user.getUsername(), List.of(),
                language));
        log.info("Candidate registered with {} uuid={}", profile.provider(), user.getUuid());
        return Optional.of(user);
    }

    private static String name(String name) {
        return name == null || name.isBlank() ? null : name.strip().replaceAll("\\s+", " ");
    }
}
