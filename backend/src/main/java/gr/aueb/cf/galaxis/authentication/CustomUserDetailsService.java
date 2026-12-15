package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {
    private final UserRepository userRepository;

    @Override
    public User loadUserByUsername(String usernameOrEmail) throws UsernameNotFoundException {
        return (usernameOrEmail.contains("@")
                ? userRepository.findByDetailsEmail(User.normalizeEmail(usernameOrEmail))
                : userRepository.findByCredentialUsername(User.normalizeUsername(usernameOrEmail)))
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }

    public User loadUserByUuid(String uuid) throws UsernameNotFoundException {
        try {
            return userRepository.findByUuid(UUID.fromString(uuid))
                    .filter(user -> !user.isDeleted())
                    .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        } catch (IllegalArgumentException e) {
            throw new UsernameNotFoundException("Malformed user id");
        }
    }
}
