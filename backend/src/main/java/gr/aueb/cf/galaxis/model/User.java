package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "users")
public class User extends AbstractEntity implements UserDetails {
    public static final long SYSTEM_ID = 0L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Το uuid βγαίνει προς τα έξω (URLs, JWT)· το id μένει εσωτερικό.
    @Column(nullable = false, unique = true, updatable = false, columnDefinition = "BINARY(16)")
    private UUID uuid = UUID.randomUUID();

    @Column(nullable = false, length = 100)
    private String firstname;

    @Column(nullable = false, length = 100)
    private String lastname;

    @Getter(AccessLevel.NONE)
    @OneToOne(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private UserDetail details;

    @OneToOne(mappedBy = "user", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private UserCredential credential;

    @OneToOne(mappedBy = "user", fetch = FetchType.LAZY)
    private RecruiterProfile recruiterProfile;

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private List<UserRole> roles = new ArrayList<>();

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private Set<UserJobCategory> jobCategories = new HashSet<>();

    @Getter(AccessLevel.NONE)
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    @BatchSize(size = 50)
    private Set<UserTechnology> technologies = new HashSet<>();

    public static final int MAX_JOB_CATEGORIES = 3;
    public static final int MAX_TECHNOLOGIES = 20;
    public static final int MIN_AGE = 18;
    public static final int MAX_AGE = 100;

    public User(String username, String email, String passwordHash, String firstname, String lastname, Role role) {
        this.firstname = firstname.strip();
        this.lastname = lastname.strip();
        this.details = new UserDetail(this, email);
        this.credential = new UserCredential(this, username, passwordHash, Instant.now());
        this.roles.add(new UserRole(this, role));
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    public static String normalizeUsername(String username) {
        return username == null ? null : username.strip().toLowerCase(Locale.ROOT);
    }

    void linkRecruiterProfile(RecruiterProfile profile) {
        this.recruiterProfile = profile;
    }

    public boolean isSystem() {
        return id != null && id == SYSTEM_ID;
    }

    // Ο διαγραμμένος λογαριασμός κρατά μόνο τη γραμμή του users, χωρίς στοιχεία.
    public boolean isDeleted() {
        return details == null && !isSystem();
    }

    // ρόλοι

    public boolean hasRole(Role expected) {
        return roles.stream().anyMatch(role -> role.getRole() == expected);
    }

    public Role getType() {
        return getRoles().stream().filter(Role::isUserType).findFirst().orElse(null);
    }

    public boolean isAdmin() {
        return hasRole(Role.ADMIN);
    }

    public void grantAdmin() {
        if (!isAdmin()) {
            roles.add(new UserRole(this, Role.ADMIN));
        }
    }

    public void revokeAdmin() throws EntityInvalidStateException {
        if (getType() == null) {
            throw new EntityInvalidStateException("User", "An administrator without a type cannot lose the right");
        }
        roles.removeIf(role -> role.getRole() == Role.ADMIN);
    }

    public String getAvatarPath() {
        return details == null ? null : details.getAvatarPath();
    }

    public List<Role> getRoles() {
        return roles.stream().map(UserRole::getRole).toList();
    }

    // στοιχεία

    public String getEmail() {
        return details == null ? null : details.getEmail();
    }

    public AccountStatus getAccountStatus() {
        return details == null ? null : details.getAccountStatus();
    }

    public void changeName(String firstname, String lastname) {
        this.firstname = firstname.strip();
        this.lastname = lastname.strip();
    }

    public void changeEmail(String email) {
        // Το username που είναι το email (εγγραφή με Google / GitHub) ακολουθεί το νέο email.
        if (getUsername().equals(getEmail())) {
            credential.changeUsername(normalizeEmail(email));
        }
        details.changeEmail(email);
    }

    public void changeAvatar(String avatarPath) {
        details.changeAvatar(avatarPath);
    }

    /** Το βιογραφικό του λογαριασμού, ή null. Το προτείνει η φόρμα της αίτησης. */
    public StoredFile getCv() {
        return details == null ? null : details.getCv();
    }

    // Μόνο ο υποψήφιος κάνει αιτήσεις, άρα μόνο αυτός κρατά βιογραφικό.
    public void changeCv(StoredFile cv) throws EntityInvalidStateException {
        if (cv != null && getType() != Role.CANDIDATE) {
            throw new EntityInvalidStateException("Cv", "Only a candidate keeps a CV in the account");
        }
        details.changeCv(cv);
    }

    /** Το username του λογαριασμού GitHub, ή null. */
    public String getGithubUsername() {
        return details == null ? null : details.getGithubUsername();
    }

    // Όπως το βιογραφικό, μέρος του προφίλ του developer: μόνο ο υποψήφιος. Κενό = κανένας λογαριασμός.
    public void changeGithubUsername(String githubUsername) {
        String username = githubUsername == null || githubUsername.isBlank() ? null : githubUsername.strip();
        if (username != null && getType() != Role.CANDIDATE) {
            throw new IllegalStateException("Only a candidate gives a GitHub account");
        }
        details.changeGithubUsername(username);
    }

    public CodeListValue getEmploymentStatus() {
        return details == null ? null : details.getEmploymentStatus();
    }

    /** Η γλώσσα των email (el / en), ή null όσο δεν την ξέρουμε (τότε en). */
    public String getLanguage() {
        return details == null || details.getLanguage() == null ? null : details.getLanguage().code();
    }

    public void changeLanguage(String language) {
        Language chosen = Language.ofCode(language)
                .orElseThrow(() -> new IllegalArgumentException("Language must be el or en"));
        if (details != null) {
            details.changeLanguage(chosen);
        }
    }

    /** Email για νέες αιτήσεις, αλλαγές κατάστασης και νέα μηνύματα (V34). Ο admin δεν έχει. */
    public boolean wantsEmailNotifications() {
        return details != null && details.isEmailNotifications();
    }

    public void changeEmailNotifications(boolean emailNotifications) {
        if (details != null) {
            details.changeEmailNotifications(emailNotifications);
        }
    }

    public List<CodeListValue> getJobCategories() {
        return jobCategories.stream()
                .map(UserJobCategory::getJobCategory)
                .sorted(Comparator.comparingInt(CodeListValue::getDisplayOrder).thenComparing(CodeListValue::getUcode))
                .toList();
    }

    public String getFullName() {
        return firstname + " " + lastname;
    }

    public LocalDate getBirthDate() {
        return details == null ? null : details.getBirthDate();
    }

    public CodeListValue getCity() {
        return details == null ? null : details.getCity();
    }

    public static boolean isOfAllowedAge(LocalDate birthDate, LocalDate today) {
        if (birthDate == null || birthDate.isAfter(today)) {
            return false;
        }
        int age = Period.between(birthDate, today).getYears();
        return age >= MIN_AGE && age <= MAX_AGE;
    }

    public void changePersonalDetails(LocalDate birthDate, CodeListValue city) {
        details.changePersonalDetails(birthDate, city);
    }

    public List<UserTechnology> getTechnologies() {
        return technologies.stream()
                .sorted(Comparator.comparing(UserTechnology::getTechnology, BY_DISPLAY_ORDER))
                .toList();
    }

    public void changeTechnologies(List<TechnologySkill> skills) {
        Map<CodeListValue, Integer> wanted = new LinkedHashMap<>();
        for (TechnologySkill skill : skills) {
            if (!skill.technology().belongsTo(CodeLists.TECHNOLOGY)) {
                throw new IllegalArgumentException(skill.technology().getUcode() + " is not a value of list "
                        + CodeLists.TECHNOLOGY);
            }
            if (skill.level() == null) {
                throw new IllegalArgumentException("Every technology of a candidate has a level");
            }
            wanted.put(skill.technology(), skill.level());
        }
        if (wanted.size() > MAX_TECHNOLOGIES) {
            throw new IllegalArgumentException("A candidate has at most " + MAX_TECHNOLOGIES + " technologies");
        }
        technologies.removeIf(existing -> !wanted.containsKey(existing.getTechnology()));
        Map<CodeListValue, UserTechnology> kept = new HashMap<>();
        technologies.forEach(existing -> kept.put(existing.getTechnology(), existing));
        wanted.forEach((technology, level) -> {
            UserTechnology existing = kept.get(technology);
            if (existing == null) {
                technologies.add(new UserTechnology(this, technology, level));
            } else if (!Objects.equals(existing.getLevel(), level)) {
                existing.changeLevel(level);
            }
        });
    }

    private static final Comparator<CodeListValue> BY_DISPLAY_ORDER =
            Comparator.comparingInt(CodeListValue::getDisplayOrder).thenComparing(CodeListValue::getUcode);

    public void changeProfile(CodeListValue employmentStatus, List<CodeListValue> categories) {
        Set<CodeListValue> wanted = new LinkedHashSet<>(categories);
        if (wanted.size() > MAX_JOB_CATEGORIES) {
            throw new IllegalArgumentException("A candidate has at most " + MAX_JOB_CATEGORIES + " job categories, not "
                    + wanted.size());
        }
        for (CodeListValue category : wanted) {
            if (!category.belongsTo(CodeLists.JOB_CATEGORY)) {
                throw new IllegalArgumentException(category.getUcode() + " is not a value of list " + CodeLists.JOB_CATEGORY);
            }
        }
        details.changeProfile(employmentStatus);
        jobCategories.removeIf(existing -> !wanted.contains(existing.getJobCategory()));
        Set<CodeListValue> kept = new HashSet<>(getJobCategories());
        wanted.stream()
                .filter(category -> !kept.contains(category))
                .forEach(category -> jobCategories.add(new UserJobCategory(this, category)));
    }

    public boolean isActive() {
        return getAccountStatus() == AccountStatus.ACTIVE;
    }

    public void activate() {
        details.changeStatus(AccountStatus.ACTIVE);
    }

    public void deactivate() {
        details.changeStatus(AccountStatus.INACTIVE);
    }

    // UserDetails

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return roles.stream()
                .map(role -> new SimpleGrantedAuthority(CodeLists.ROLE.ucodeOf(role.getRole())))
                .toList();
    }

    @Override
    public String getUsername() {
        return credential == null ? null : credential.getUsername();
    }

    @Override
    public String getPassword() {
        return credential == null ? null : credential.getPasswordHash();
    }

    @Override
    public boolean isEnabled() {
        return isActive();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof User other)) return false;
        return Objects.equals(uuid, other.getUuid());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(uuid);
    }
}
