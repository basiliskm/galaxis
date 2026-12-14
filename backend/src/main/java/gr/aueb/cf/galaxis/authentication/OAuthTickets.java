package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.model.IdentityProvider;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Τα εισιτήρια μιας χρήσης ανάμεσα στον πάροχο και την οθόνη (docs/02 §23).
 *
 * Το JWT δεν μπαίνει ποτέ σε URL: μετά το Google / GitHub το backend στέλνει τον browser στην οθόνη με ένα
 * εισιτήριο, και η οθόνη το ανταλλάσσει με POST. Δύο είδη:
 * <ul>
 *   <li><b>login</b>: γνωστός χρήστης, ισχύει 2′ και μία φορά·</li>
 *   <li><b>εγγραφή</b>: άγνωστο email· η οθόνη συμπληρώνει τα υπόλοιπα στοιχεία, για 30′. Μόλις γραφτεί ο
 *   χρήστης, το ίδιο εισιτήριο γίνεται login, ώστε να μπει χωρίς δεύτερο γύρο στον πάροχο.</li>
 * </ul>
 * Ζουν στη μνήμη (ένα backend): μια επανεκκίνηση τα χάνει, και ο χρήστης απλώς ξαναπατά το κουμπί.
 * Κρατιέται μόνο το SHA-256 τους, όπως στα verification_codes.
 */
@Component
public class OAuthTickets {
    public static final Duration LOGIN_VALID_FOR = Duration.ofMinutes(2);
    public static final Duration SIGNUP_VALID_FOR = Duration.ofMinutes(30);

    public sealed interface Ticket permits Login, Signup {
        Instant expiresAt();
    }

    public record Login(long userId, IdentityProvider provider, Instant expiresAt) implements Ticket {
    }

    public record Signup(ProviderProfile profile, Instant expiresAt) implements Ticket {
    }

    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;

    public OAuthTickets(Clock clock) {
        this.clock = clock;
    }

    public String issueLogin(long userId, IdentityProvider provider) {
        return put(new Login(userId, provider, Instant.now(clock).plus(LOGIN_VALID_FOR)));
    }

    public String issueSignup(ProviderProfile profile) {
        return put(new Signup(profile, Instant.now(clock).plus(SIGNUP_VALID_FOR)));
    }

    /** Παίρνει το εισιτήριο και το σβήνει: δεύτερη χρήση δεν γίνεται. */
    public Optional<Ticket> take(String ticket) {
        if (ticket == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(tickets.remove(VerificationService.sha256(ticket))).filter(this::open);
    }

    /** Το εισιτήριο εγγραφής, χωρίς να σβηστεί: μια εγγραφή που αποτυγχάνει ξαναδοκιμάζει με το ίδιο. */
    public Optional<Signup> signup(String ticket) {
        if (ticket == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(tickets.get(VerificationService.sha256(ticket)))
                .filter(this::open)
                .filter(Signup.class::isInstance).map(Signup.class::cast);
    }

    /** Ο χρήστης γράφτηκε: το εισιτήριο εγγραφής γίνεται εισιτήριο login. */
    public void signedUp(String ticket, long userId, IdentityProvider provider) {
        tickets.computeIfPresent(VerificationService.sha256(ticket), (hash, found) -> found instanceof Signup
                ? new Login(userId, provider, Instant.now(clock).plus(LOGIN_VALID_FOR)) : found);
    }

    private String put(Ticket ticket) {
        Instant now = Instant.now(clock);
        tickets.values().removeIf(old -> !now.isBefore(old.expiresAt()));
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tickets.put(VerificationService.sha256(value), ticket);
        return value;
    }

    private boolean open(Ticket ticket) {
        return Instant.now(clock).isBefore(ticket.expiresAt());
    }
}
