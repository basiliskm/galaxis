package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.model.converter.AccountStatusConverter;
import gr.aueb.cf.galaxis.model.converter.LanguageConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "user_details")
public class UserDetail extends AbstractEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    private User user;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employment_status_id")
    private CodeListValue employmentStatus;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "city_id")
    private CodeListValue city;

    @Column(name = "avatar_path", length = 255)
    private String avatarPath;

    // Το βιογραφικό του λογαριασμού· κάθε αίτηση κρατά δικό της αντίγραφο (V26).
    @Column(name = "cv_file_name", length = 255)
    private String cvFileName;

    @Column(name = "cv_size_bytes")
    private Long cvSizeBytes;

    @Column(name = "cv_storage_path", length = 500)
    private String cvStoragePath;

    @Column(name = "github_username", length = 39)
    private String githubUsername;

    // Η γλώσσα των email (λίστα LANGUAGE, V36): η τελευταία που διάλεξε στην εφαρμογή. Κενή = αγγλικά.
    @Convert(converter = LanguageConverter.class)
    @Column(name = "language_id")
    private Language language;

    @Column(name = "email_notifications", nullable = false)
    private boolean emailNotifications = true;

    @Convert(converter = AccountStatusConverter.class)
    @Column(name = "active_id", nullable = false)
    private AccountStatus accountStatus;

    UserDetail(User user, String email) {
        this.user = user;
        this.email = User.normalizeEmail(email);
        this.accountStatus = AccountStatus.ACTIVE;
    }

    void changeEmail(String email) {
        this.email = User.normalizeEmail(email);
    }

    void changeAvatar(String avatarPath) {
        this.avatarPath = avatarPath;
    }

    StoredFile getCv() {
        return cvStoragePath == null ? null
                : new StoredFile(cvFileName, Application.CV_CONTENT_TYPE, cvSizeBytes, cvStoragePath);
    }

    void changeCv(StoredFile cv) {
        this.cvFileName = cv == null ? null : cv.fileName();
        this.cvSizeBytes = cv == null ? null : cv.sizeBytes();
        this.cvStoragePath = cv == null ? null : cv.storagePath();
    }

    void changeGithubUsername(String githubUsername) {
        this.githubUsername = githubUsername;
    }

    void changeLanguage(Language language) {
        this.language = language;
    }

    void changeEmailNotifications(boolean emailNotifications) {
        this.emailNotifications = emailNotifications;
    }

    void changeProfile(CodeListValue employmentStatus) {
        requireList(employmentStatus, CodeLists.EMPLOYMENT_STATUS);
        this.employmentStatus = employmentStatus;
    }

    void changePersonalDetails(LocalDate birthDate, CodeListValue city) {
        requireList(city, CodeLists.CITY);
        this.birthDate = birthDate;
        this.city = city;
    }

    void changeStatus(AccountStatus status) {
        this.accountStatus = status;
    }

    private static void requireList(CodeListValue value, String listCode) {
        if (value != null && !value.belongsTo(listCode)) {
            throw new IllegalArgumentException(value.getUcode() + " is not a value of list " + listCode);
        }
    }
}
