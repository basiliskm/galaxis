package gr.aueb.cf.galaxis.repository;

import gr.aueb.cf.galaxis.model.IdentityProvider;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.UserIdentity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserIdentityRepository extends JpaRepository<UserIdentity, Long> {
    Optional<UserIdentity> findByProviderAndSubject(IdentityProvider provider, String subject);

    Optional<UserIdentity> findByUserAndProvider(User user, IdentityProvider provider);
}
