package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProfilePhotosTest {
    // SHA-256 του "ada@example.com"
    private static final String ADA_HASH = "b5fc85e55755f9e0d030a10ab4429b6b2944855f9a0d60077fe832becbc41d72";

    private final PhotoDownloader downloader = mock(PhotoDownloader.class);
    private final IFileStorageService storage = mock(IFileStorageService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final User ada = new User("ada", "ada@example.com", "x", "Ada", "Lovelace", Role.CANDIDATE);

    private ProfilePhotos photos(boolean enabled) {
        return new ProfilePhotos(downloader, storage, users, mock(PlatformTransactionManager.class), enabled);
    }

    @Test
    void firstTheProviderThenGravatarWithTheHashOfTheEmail() {
        assertThat(ProfilePhotos.sources(new ProfilePhotoWanted(UUID.randomUUID(), " Ada@Example.com ",
                "https://lh3.googleusercontent.com/a/ACg8oc=s96-c")))
                .extracting(URI::toString)
                .containsExactly("https://lh3.googleusercontent.com/a/ACg8oc=s256-c",
                        "https://gravatar.com/avatar/" + ADA_HASH + "?s=256&d=404");
    }

    @Test
    void onlyTheKnownHostsOfGoogleAndGitHubOverHttps() {
        assertThat(ProfilePhotos.providerPicture("https://avatars.githubusercontent.com/u/42?v=4"))
                .contains(URI.create("https://avatars.githubusercontent.com/u/42?v=4&s=256"));
        assertThat(ProfilePhotos.providerPicture("http://lh3.googleusercontent.com/a/x")).isEmpty();
        assertThat(ProfilePhotos.providerPicture("https://googleusercontent.com.evil.example/a")).isEmpty();
        assertThat(ProfilePhotos.providerPicture("https://lh3.googleusercontent.com:8443/a")).isEmpty();
        assertThat(ProfilePhotos.providerPicture("https://me@avatars.githubusercontent.com/u/1")).isEmpty();
        assertThat(ProfilePhotos.providerPicture("https://169.254.169.254/latest")).isEmpty();
        assertThat(ProfilePhotos.providerPicture("not a url")).isEmpty();
        assertThat(ProfilePhotos.providerPicture(null)).isEmpty();
    }

    @Test
    void theFirstImageFoundBecomesThePhotoOfAnAccountWithoutOne() throws Exception {
        UUID uuid = UUID.randomUUID();
        byte[] png = { 1, 2, 3 };
        when(downloader.download(any(), anyLong())).thenReturn(Optional.empty(), Optional.of(png));
        when(storage.storeImage(png, "Avatar")).thenReturn("images/new.png");
        when(users.findByUuid(uuid)).thenReturn(Optional.of(ada));

        photos(true).onAccountCreated(new ProfilePhotoWanted(uuid, "ada@example.com",
                "https://lh3.googleusercontent.com/a/x"));

        assertThat(ada.getAvatarPath()).isEqualTo("images/new.png");
        verify(storage, never()).delete(any());
    }

    @Test
    void aPhotoTheUserUploadedMeanwhileStays() throws Exception {
        UUID uuid = UUID.randomUUID();
        byte[] png = { 1, 2, 3 };
        ada.changeAvatar("images/mine.png");
        when(downloader.download(any(), anyLong())).thenReturn(Optional.of(png));
        when(storage.storeImage(png, "Avatar")).thenReturn("images/new.png");
        when(users.findByUuid(uuid)).thenReturn(Optional.of(ada));

        photos(true).onAccountCreated(new ProfilePhotoWanted(uuid, "ada@example.com", null));

        assertThat(ada.getAvatarPath()).isEqualTo("images/mine.png");
        verify(storage).delete("images/new.png");
    }

    @Test
    void somethingThatIsNotAnImageIsSkipped() throws Exception {
        byte[] html = "<html>".getBytes();
        when(downloader.download(any(), anyLong())).thenReturn(Optional.of(html));
        when(storage.storeImage(eq(html), any())).thenThrow(new EntityInvalidArgumentException("Avatar", "not an image"));

        photos(true).onAccountCreated(new ProfilePhotoWanted(UUID.randomUUID(), "ada@example.com", null));

        verifyNoInteractions(users);
    }

    @Test
    void whenTurnedOffNothingIsAsked() {
        photos(false).onAccountCreated(new ProfilePhotoWanted(UUID.randomUUID(), "ada@example.com", null));

        verifyNoInteractions(downloader, storage, users);
    }
}
