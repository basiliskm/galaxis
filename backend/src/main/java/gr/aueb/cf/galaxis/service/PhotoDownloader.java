package gr.aueb.cf.galaxis.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

// Χωρίς ανακατευθύνσεις: δεν φεύγει ποτέ προς άλλον host από αυτόν που έλεγξε το ProfilePhotos.
@Component
@Slf4j
public class PhotoDownloader {
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public Optional<byte[]> download(URI uri, long maxBytes) {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(5))
                .header("Accept", "image/png, image/jpeg, image/webp")
                .GET()
                .build();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    return Optional.empty();
                }
                byte[] content = body.readNBytes((int) maxBytes + 1);
                return content.length == 0 || content.length > maxBytes ? Optional.empty() : Optional.of(content);
            }
        } catch (IOException e) {
            log.warn("Profile photo not downloaded from {}: {}", uri.getHost(), e.getMessage());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }
}
