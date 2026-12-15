package gr.aueb.cf.galaxis.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "user_credentials")
public class UserCredential extends AbstractEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    private User user;

    @Column(nullable = false, unique = true, length = 150)
    private String username;

    // NULL: λογαριασμός από Google / GitHub που δεν έχει ορίσει ακόμη κωδικό.
    @Column(name = "password_hash", length = 100)
    private String passwordHash;

    @Column(name = "last_login", columnDefinition = "DATETIME(6)")
    private Instant lastLogin;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "locked_until", columnDefinition = "DATETIME(6)")
    private Instant lockedUntil;

    @Column(name = "password_changed", nullable = false, columnDefinition = "DATETIME(6)")
    private Instant passwordChanged;

    @Column(name = "tokens_valid_after", columnDefinition = "DATETIME(6)")
    private Instant tokensValidAfter;

    UserCredential(User user, String username, String passwordHash, Instant now) {
        this.user = user;
        this.username = User.normalizeUsername(username);
        this.passwordHash = passwordHash;
        this.passwordChanged = now;
    }

    public boolean isLockedAt(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    public boolean recordFailedLogin(Instant now, int maxAttempts, Duration lockFor) {
        failedAttempts++;
        if (failedAttempts >= maxAttempts) {
            lockedUntil = now.plus(lockFor);
            failedAttempts = 0;
            return true;
        }
        return false;
    }

    public void recordSuccessfulLogin(Instant now) {
        lastLogin = now;
        failedAttempts = 0;
        lockedUntil = null;
    }

    public void revokeTokens(Instant now) {
        tokensValidAfter = now.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1);
    }

    public boolean acceptsTokenIssuedAt(Instant issuedAt) {
        return tokensValidAfter == null || (issuedAt != null && !issuedAt.isBefore(tokensValidAfter));
    }

    void changeUsername(String username) {
        this.username = User.normalizeUsername(username);
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }

    public void changePassword(String newPasswordHash, Instant now) {
        this.passwordHash = newPasswordHash;
        this.passwordChanged = now;
    }

    public void resetPassword(String newPasswordHash, Instant now) {
        changePassword(newPasswordHash, now);
        revokeTokens(now);
        failedAttempts = 0;
        lockedUntil = null;
    }
}
