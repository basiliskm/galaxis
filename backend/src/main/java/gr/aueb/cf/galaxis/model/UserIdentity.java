package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.model.converter.IdentityProviderConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// Ένας λογαριασμός Google ή GitHub που μπαίνει σε έναν χρήστη (V27). Η σύνδεση γίνεται με το subject,
// που δεν αλλάζει ποτέ στον πάροχο· το email κρατιέται μόνο για να ξέρουμε με ποιο συνδέθηκε.
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "user_identities")
public class UserIdentity extends AbstractEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Convert(converter = IdentityProviderConverter.class)
    @Column(name = "provider_id", nullable = false, updatable = false)
    private IdentityProvider provider;

    @Column(nullable = false, length = 255, updatable = false)
    private String subject;

    @Column(nullable = false, length = 150, updatable = false)
    private String email;

    @Column(name = "last_login", columnDefinition = "DATETIME(6)")
    private Instant lastLogin;

    public UserIdentity(User user, IdentityProvider provider, String subject, String email) {
        this.user = user;
        this.provider = provider;
        this.subject = subject;
        this.email = User.normalizeEmail(email);
    }

    public void recordLogin(Instant now) {
        this.lastLogin = now;
    }
}
