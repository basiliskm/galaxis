package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

// Ο server την κατεβάζει μία φορά και την κρατά, ώστε ο browser να μη ζητά ποτέ κάτι από Google, GitHub ή Gravatar.
@Component
@Slf4j
public class ProfilePhotos {
    private static final String GRAVATAR = "https://gravatar.com/avatar/%s?s=256&d=404";
    private static final int SIZE = 256;

    private final PhotoDownloader downloader;
    private final IFileStorageService fileStorageService;
    private final UserRepository userRepository;
    private final TransactionTemplate transaction;
    private final boolean enabled;

    public ProfilePhotos(PhotoDownloader downloader, IFileStorageService fileStorageService,
                         UserRepository userRepository, PlatformTransactionManager transactionManager,
                         @Value("${app.profile-photos.enabled:true}") boolean enabled) {
        this.downloader = downloader;
        this.fileStorageService = fileStorageService;
        this.userRepository = userRepository;
        this.transaction = new TransactionTemplate(transactionManager);
        this.enabled = enabled;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAccountCreated(ProfilePhotoWanted event) {
        if (!enabled) {
            return;
        }
        for (URI source : sources(event)) {
            Optional<String> stored = downloader.download(source, FileStorageService.MAX_IMAGE_BYTES)
                    .flatMap(this::store);
            if (stored.isPresent()) {
                attach(event, stored.get(), source.getHost());
                return;
            }
        }
    }

    // Με τη σειρά: ο πάροχος, μόνο από τους γνωστούς hosts του, και μετά το Gravatar.
    static List<URI> sources(ProfilePhotoWanted event) {
        List<URI> sources = new ArrayList<>();
        providerPicture(event.providerPictureUrl()).ifPresent(sources::add);
        if (event.email() != null && !event.email().isBlank()) {
            sources.add(URI.create(GRAVATAR.formatted(sha256(event.email().strip().toLowerCase(Locale.ROOT)))));
        }
        return sources;
    }

    static Optional<URI> providerPicture(String url) {
        if (url == null || url.isBlank()) {
            return Optional.empty();
        }
        URI uri;
        try {
            uri = URI.create(url.strip());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || uri.getPort() != -1) {
            return Optional.empty();
        }
        // Google: το μέγεθος είναι στο τέλος του URL (=s96-c). GitHub: παράμετρος s.
        if (host.endsWith(".googleusercontent.com")) {
            return Optional.of(URI.create(uri.toString().replaceFirst("=s\\d+(-c)?$", "") + "=s" + SIZE + "-c"));
        }
        if (host.equals("avatars.githubusercontent.com")) {
            return Optional.of(URI.create(uri + (uri.getRawQuery() == null ? "?" : "&") + "s=" + SIZE));
        }
        return Optional.empty();
    }

    private Optional<String> store(byte[] content) {
        try {
            return Optional.of(fileStorageService.storeImage(content, "Avatar"));
        } catch (EntityInvalidArgumentException e) {
            return Optional.empty();
        }
    }

    // Μόνο αν ο χρήστης δεν έχει ανεβάσει στο μεταξύ δική του.
    private void attach(ProfilePhotoWanted event, String path, String host) {
        Boolean attached = transaction.execute(status -> userRepository.findByUuid(event.userUuid())
                .filter(user -> !user.isDeleted() && user.getAvatarPath() == null)
                .map(user -> {
                    user.changeAvatar(path);
                    userRepository.save(user);
                    return true;
                })
                .orElse(false));
        if (Boolean.TRUE.equals(attached)) {
            log.info("Profile photo from {} for {}", host, event.userUuid());
        } else {
            fileStorageService.delete(path);
        }
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
