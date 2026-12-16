package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.authentication.CandidateRegistered;
import org.springframework.context.ApplicationEventPublisher;
import gr.aueb.cf.galaxis.authentication.ClientInfo;
import gr.aueb.cf.galaxis.authentication.LoginHistory;
import gr.aueb.cf.galaxis.authentication.OAuthLoginService;
import gr.aueb.cf.galaxis.authentication.VerificationService;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException.Reason;
import gr.aueb.cf.galaxis.dto.CandidateRegisterDTO;
import gr.aueb.cf.galaxis.dto.CandidateSignupDTO;
import gr.aueb.cf.galaxis.dto.RecruiterInsertDTO;
import gr.aueb.cf.galaxis.dto.TechnologySkillInsertDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.VerificationStartedDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.LoginEvent;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.VerificationPurpose;
import gr.aueb.cf.galaxis.repository.CompanyRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import jakarta.persistence.EntityManager;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {
    private static final ClientInfo CLIENT = new ClientInfo("10.0.0.7", "JUnit");
    // 11/12/2026 στην Ελλάδα.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-11T10:00:00Z"), ZoneId.of("Europe/Athens"));
    private static final LocalDate BORN = LocalDate.of(1990, 5, 1);

    @Mock private UserRepository userRepository;
    @Mock private RecruiterProfileRepository recruiterProfileRepository;
    @Mock private CompanyRepository companyRepository;
    @Mock private ICodeListService codeListService;
    @Mock private LoginHistory loginHistory;
    @Mock private VerificationService verificationService;
    @Mock private PasswordEncoder passwordEncoder;
    @Spy private Mapper mapper;
    @Mock private AccountEraser accountEraser;
    @Mock private ApplicationEventPublisher events;
    @Mock private UploadedFiles uploadedFiles;
    @Mock private OAuthLoginService oauthLoginService;
    @Mock private EntityManager entityManager;

    private UserService userService;

    private final Company acme = new Company("Acme", null, null);
    private final User admin = new User("admin", "admin@galaxis.local", "x", "System", "Administrator", Role.ADMIN);
    private final CodeListValue fullTime =
            new CodeListValue(CodeLists.EMPLOYMENT_STATUS, "EMP_FULL_TIME", "Full-time employee", 10);
    private final CodeListValue backend = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_BACKEND", "Backend", 10);
    private final CodeListValue athens = new CodeListValue(CodeLists.CITY, "CITY_ATHENS", "Athens", 10);
    private final CodeListValue languages = new CodeListValue(CodeLists.TECH_GROUP, "TG_LANGUAGE", "Languages", 10);
    private final CodeListValue java = technology("TECH_JAVA", "Java", 10);
    private final CodeListValue plsql = technology("TECH_PLSQL", "PL/SQL", 20);

    private CodeListValue technology(String ucode, String name, int order) {
        CodeListValue value = new CodeListValue(CodeLists.TECHNOLOGY, ucode, name, order);
        value.changeGroup(languages);
        return value;
    }

    @BeforeEach
    void setUp() {
        userService = new UserService(userRepository, recruiterProfileRepository, companyRepository,
                codeListService, loginHistory, verificationService, passwordEncoder, mapper, accountEraser, events,
                new TechnologyChoices(codeListService), CLOCK, uploadedFiles, oauthLoginService, entityManager);
    }

    private static CandidateRegisterDTO candidate(String username, String email) {
        return candidate(username, email, BORN, List.of(skill(4L, 9), skill(5L, 6)));
    }

    private static CandidateRegisterDTO candidate(String username, String email, LocalDate birthDate,
                                                  List<TechnologySkillInsertDTO> technologies) {
        return new CandidateRegisterDTO(username, email, "Secret#123", "Secret#123", "Maria", "Papadopoulou",
                1L, List.of(2L, 2L), birthDate, 3L, technologies, null, "token", null, "el");
    }

    private static TechnologySkillInsertDTO skill(Long id, Integer level) {
        return new TechnologySkillInsertDTO(id, level);
    }

    private static CandidateSignupDTO signup(String username, String email) {
        return new CandidateSignupDTO(username, email, "Maria", "Papadopoulou", 1L, List.of(2L), BORN, 3L,
                List.of(skill(4L, 3)), null, "el");
    }

    private static RecruiterInsertDTO recruiter(Long companyId) {
        return new RecruiterInsertDTO("anna", "anna@acme.example", "Secret#123", "Anna", "Recruiter", companyId);
    }

    private void listsAccept() throws Exception {
        when(codeListService.requireActiveValue(1L, CodeLists.EMPLOYMENT_STATUS, "EmploymentStatus")).thenReturn(fullTime);
        when(codeListService.requireActiveValue(2L, CodeLists.JOB_CATEGORY, "JobCategory")).thenReturn(backend);
        lenient().when(codeListService.requireActiveValue(3L, CodeLists.CITY, "City")).thenReturn(athens);
        lenient().when(codeListService.requireActiveValue(4L, CodeLists.TECHNOLOGY, "Technology")).thenReturn(java);
        lenient().when(codeListService.requireActiveValue(5L, CodeLists.TECHNOLOGY, "Technology")).thenReturn(plsql);
    }

    @Test
    void registerStoresAHashedPasswordTheProfileAndASignupLine() throws Exception {
        listsAccept();
        when(passwordEncoder.encode("Secret#123")).thenReturn("{bcrypt}hash");
        when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));

        UserReadOnlyDTO result = userService.registerCandidate(candidate("Maria.P", "Maria@Example.com"), CLIENT);

        // Το token πρέπει να είναι της εγγραφής ΚΑΙ του ίδιου email.
        verify(verificationService).consume("token", VerificationPurpose.SIGNUP, "Maria@Example.com");
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().getPassword()).isEqualTo("{bcrypt}hash");
        assertThat(saved.getValue().getType()).isEqualTo(Role.CANDIDATE);
        assertThat(saved.getValue().isAdmin()).isFalse();
        assertThat(saved.getValue().isActive()).isTrue();
        verify(loginHistory).record(saved.getValue(), LoginEvent.SIGNUP, CLIENT);

        assertThat(result.username()).isEqualTo("maria.p");
        assertThat(result.email()).isEqualTo("maria@example.com");
        assertThat(result.type()).isEqualTo("CANDIDATE");
        assertThat(result.employmentStatus()).isEqualTo("EMP_FULL_TIME");
        assertThat(result.jobCategories()).containsExactly("CAT_BACKEND");
        assertThat(result.birthDate()).isEqualTo(BORN);
        assertThat(result.city()).isEqualTo("CITY_ATHENS");
        assertThat(result.technologies()).extracting(t -> t.technology().ucode() + ":" + t.level())
                .containsExactly("TECH_JAVA:9", "TECH_PLSQL:6");

        verify(events).publishEvent(new CandidateRegistered(saved.getValue().getUuid(), "maria@example.com", "Maria", "maria.p",
                List.of("Backend"), "el"));
    }

    @Test
    void aCandidateUnder18OrBornInTheFutureCannotRegister() throws Exception {
        listsAccept();

        for (LocalDate birthDate : List.of(LocalDate.of(2008, 12, 12), LocalDate.of(2027, 1, 1))) {
            assertThatThrownBy(() -> userService.registerCandidate(
                    candidate("maria", "maria@example.com", birthDate, List.of(skill(4L, 6))), CLIENT))
                    .isInstanceOf(EntityInvalidArgumentException.class)
                    .hasFieldOrPropertyWithValue("code", "BirthDateInvalidArgument");
        }
        verify(userRepository, never()).save(any());
    }

    @Test
    void aCandidateWhoTurns18TodayCanRegister() throws Exception {
        listsAccept();
        when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));

        UserReadOnlyDTO result = userService.registerCandidate(
                candidate("maria", "maria@example.com", LocalDate.of(2008, 12, 11), List.of(skill(4L, 3))),
                CLIENT);

        assertThat(result.birthDate()).isEqualTo(LocalDate.of(2008, 12, 11));
    }

    @Test
    void everyTechnologyOfACandidateNeedsALevelFrom1To10() throws Exception {
        listsAccept();

        assertThatThrownBy(() -> userService.registerCandidate(
                candidate("maria", "maria@example.com", BORN, List.of(skill(4L, null))), CLIENT))
                .hasFieldOrPropertyWithValue("code", "SkillLevelInvalidArgument");
        for (int level : List.of(0, 11)) {
            assertThatThrownBy(() -> userService.registerCandidate(
                    candidate("maria", "maria@example.com", BORN, List.of(skill(4L, level))), CLIENT))
                    .hasFieldOrPropertyWithValue("code", "SkillLevelInvalidArgument");
        }
        verify(userRepository, never()).save(any());
    }

    @Test
    void registerRejectsAnEmailInUseWhateverTheCase() {
        when(userRepository.existsByDetailsEmail("maria@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.registerCandidate(candidate("maria", "MARIA@example.com"), CLIENT))
                .isInstanceOf(EntityAlreadyExistsException.class)
                .hasFieldOrPropertyWithValue("code", "EmailAlreadyExists");
        verify(userRepository, never()).save(any());
        verifyNoInteractions(loginHistory);
        verifyNoInteractions(events);
    }

    @Test
    void registerRejectsAUsernameInUseWhateverTheCase() {
        when(userRepository.existsByCredentialUsername("maria")).thenReturn(true);

        assertThatThrownBy(() -> userService.registerCandidate(candidate("MARIA", "other@example.com"), CLIENT))
                .isInstanceOf(EntityAlreadyExistsException.class)
                .hasFieldOrPropertyWithValue("code", "UsernameAlreadyExists");
        verify(userRepository, never()).save(any());
    }

    @Test
    void aValueOutsideItsListStopsTheRegistration() throws Exception {
        when(codeListService.requireActiveValue(1L, CodeLists.EMPLOYMENT_STATUS, "EmploymentStatus"))
                .thenThrow(new EntityInvalidArgumentException("EmploymentStatus", "not a value of the list"));

        assertThatThrownBy(() -> userService.registerCandidate(candidate("maria", "maria@example.com"), CLIENT))
                .isInstanceOf(EntityInvalidArgumentException.class);
        verify(userRepository, never()).save(any());
        verifyNoInteractions(loginHistory);
    }

    @Test
    void aTokenThatDoesNotMatchStopsTheRegistration() throws Exception {
        listsAccept();
        doThrow(new VerificationException(Reason.TOKEN_INVALID)).when(verificationService)
                .consume(anyString(), eq(VerificationPurpose.SIGNUP), anyString());

        assertThatThrownBy(() -> userService.registerCandidate(candidate("maria", "maria@example.com"), CLIENT))
                .isInstanceOf(VerificationException.class)
                .hasFieldOrPropertyWithValue("code", "VERIFICATION_TOKEN_INVALID");
        verify(userRepository, never()).save(any());
        verifyNoInteractions(loginHistory);
    }

    @Test
    void theSignupCodeIsSentOnlyAfterTheSameChecksAsTheRegistration() throws Exception {
        listsAccept();
        VerificationStartedDTO started = new VerificationStartedDTO(UUID.randomUUID(), Instant.now(), 60);
        when(verificationService.issue(VerificationPurpose.SIGNUP, "maria@example.com", null, true, "el", CLIENT))
                .thenReturn(started);

        assertThat(userService.startCandidateSignup(signup("maria", "maria@example.com"), CLIENT)).isSameAs(started);
        verify(userRepository, never()).save(any());
    }

    @Test
    void noSignupCodeForAnEmailInUse() throws Exception {
        when(userRepository.existsByDetailsEmail("maria@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.startCandidateSignup(signup("maria", "maria@example.com"), CLIENT))
                .isInstanceOf(EntityAlreadyExistsException.class);
        verify(verificationService, never()).issue(any(), anyString(), isNull(), anyBoolean(), anyString(), any());
    }

    @Test
    void aRecruiterIsLinkedToTheirCompany() throws Exception {
        when(companyRepository.findById(1L)).thenReturn(Optional.of(acme));
        when(userRepository.save(any(User.class))).thenAnswer(call -> call.getArgument(0));

        UserReadOnlyDTO result = userService.createRecruiter(recruiter(1L));

        assertThat(result.type()).isEqualTo("RECRUITER");
        assertThat(result.admin()).isFalse();
        assertThat(result.username()).isEqualTo("anna");
        ArgumentCaptor<RecruiterProfile> profile = ArgumentCaptor.forClass(RecruiterProfile.class);
        verify(recruiterProfileRepository).save(profile.capture());
        assertThat(profile.getValue().getCompany()).isEqualTo(acme);
        assertThat(profile.getValue().getUser().getEmail()).isEqualTo("anna@acme.example");
    }

    @Test
    void aRecruiterNeedsAnExistingCompany() {
        when(companyRepository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.createRecruiter(recruiter(9L)))
                .isInstanceOf(EntityInvalidArgumentException.class);
        verify(userRepository, never()).save(any());
        verify(recruiterProfileRepository, never()).save(any());
    }

    @Test
    void anAdminCannotDeactivateThemselves() {
        when(userRepository.findByUuid(admin.getUuid())).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> userService.setActive(admin.getUuid(), false, admin))
                .isInstanceOf(EntityInvalidArgumentException.class);
        assertThat(admin.isActive()).isTrue();
    }

    @Test
    void deactivatingAnotherUserWorks() throws Exception {
        User maria = new User("maria", "maria@example.com", "x", "Maria", "Papadopoulou", Role.CANDIDATE);
        when(userRepository.findByUuid(maria.getUuid())).thenReturn(Optional.of(maria));

        UserReadOnlyDTO result = userService.setActive(maria.getUuid(), false, admin);

        assertThat(result.active()).isFalse();
        assertThat(maria.isEnabled()).isFalse();
    }

    @Test
    void anUnknownUserIsNotFound() {
        User ghost = new User("ghost", "ghost@example.com", "x", "G", "H", Role.CANDIDATE);
        when(userRepository.findByUuid(ghost.getUuid())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.setActive(ghost.getUuid(), true, admin))
                .isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void theSystemUserIsNotAnAccountTheAdminCanChange() {
        User system = new User("system", "system@galaxis.local", "x", "System", "GalAxis", Role.ADMIN);
        ReflectionTestUtils.setField(system, "id", User.SYSTEM_ID);
        when(userRepository.findByUuid(system.getUuid())).thenReturn(Optional.of(system));

        assertThatThrownBy(() -> userService.setActive(system.getUuid(), false, admin))
                .isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> userService.deleteUser(system.getUuid(), admin))
                .isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(accountEraser);
    }

    // διαγραφή

    @Test
    void anActiveAccountIsDeactivatedBeforeItIsDeleted() {
        User maria = new User("maria", "maria@example.com", "x", "Maria", "Papadopoulou", Role.CANDIDATE);
        when(userRepository.findByUuid(maria.getUuid())).thenReturn(Optional.of(maria));

        assertThatThrownBy(() -> userService.deleteUser(maria.getUuid(), admin))
                .isInstanceOf(EntityInvalidStateException.class);
        verifyNoInteractions(accountEraser);
    }

    @Test
    void aDeactivatedAccountIsErasedByTheAdmin() throws Exception {
        User maria = new User("maria", "maria@example.com", "x", "Maria", "Papadopoulou", Role.CANDIDATE);
        maria.deactivate();
        when(userRepository.findByUuid(maria.getUuid())).thenReturn(Optional.of(maria));

        userService.deleteUser(maria.getUuid(), admin);

        verify(accountEraser).erase(maria, admin);
    }

    @Test
    void anAlreadyDeletedAccountIsNotFound() {
        User gone = new User("gone", "gone@example.com", "x", "Gone", "User", Role.CANDIDATE);
        ReflectionTestUtils.setField(gone, "details", null);
        when(userRepository.findByUuid(gone.getUuid())).thenReturn(Optional.of(gone));

        assertThat(gone.isDeleted()).isTrue();
        assertThatThrownBy(() -> userService.deleteUser(gone.getUuid(), admin))
                .isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> userService.setActive(gone.getUuid(), true, admin))
                .isInstanceOf(EntityNotFoundException.class);
    }
}
