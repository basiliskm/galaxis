package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.authentication.CandidateRegistered;
import gr.aueb.cf.galaxis.authentication.ClientInfo;
import gr.aueb.cf.galaxis.authentication.LoginHistory;
import gr.aueb.cf.galaxis.authentication.OAuthLoginService;
import gr.aueb.cf.galaxis.authentication.ProviderProfile;
import gr.aueb.cf.galaxis.authentication.VerificationService;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException;
import gr.aueb.cf.galaxis.dto.CandidateRegisterDTO;
import gr.aueb.cf.galaxis.dto.CandidateSignupDTO;
import gr.aueb.cf.galaxis.dto.CompanyRecruiterDTO;
import gr.aueb.cf.galaxis.dto.CompanyRecruiterInsertDTO;
import gr.aueb.cf.galaxis.dto.EmployerRegisterDTO;
import gr.aueb.cf.galaxis.dto.EmployerSignupDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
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
import gr.aueb.cf.galaxis.model.TechnologySkill;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.VerificationPurpose;
import gr.aueb.cf.galaxis.repository.CompanyRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserService implements IUserService {
    private final UserRepository userRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final CompanyRepository companyRepository;
    private final ICodeListService codeListService;
    private final LoginHistory loginHistory;
    private final VerificationService verificationService;
    private final PasswordEncoder passwordEncoder;
    private final Mapper mapper;
    private final AccountEraser accountEraser;
    private final ApplicationEventPublisher events;
    private final TechnologyChoices technologyChoices;
    private final Clock clock;
    private final UploadedFiles uploadedFiles;
    private final OAuthLoginService oauthLoginService;
    private final EntityManager entityManager;

    @Override
    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, EntityInvalidArgumentException.class,
            VerificationException.class })
    public VerificationStartedDTO startCandidateSignup(CandidateSignupDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        checkCandidate(dto.username(), dto.email(), dto.employmentStatusId(), dto.jobCategoryIds(), dto.birthDate(),
                dto.cityId(), dto.technologies());
        return verificationService.issue(VerificationPurpose.SIGNUP, dto.email(), null, true, dto.language(), client);
    }

    @Override
    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, EntityInvalidArgumentException.class,
            VerificationException.class })
    public UserReadOnlyDTO registerCandidate(CandidateRegisterDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        return registerCandidate(dto, null, client);
    }

    @Override
    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, EntityInvalidArgumentException.class,
            VerificationException.class })
    public UserReadOnlyDTO registerCandidate(CandidateRegisterDTO dto, MultipartFile cv, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        CandidateLists lists = checkCandidate(dto.username(), dto.email(), dto.employmentStatusId(),
                dto.jobCategoryIds(), dto.birthDate(), dto.cityId(), dto.technologies());
        ProviderProfile identity = proveEmail(dto.verificationToken(), dto.identityToken(), dto.email());

        User user = new User(dto.username(), dto.email(), passwordHash(dto.password()),
                dto.firstname(), dto.lastname(), Role.CANDIDATE);
        user.changeProfile(lists.employmentStatus(), lists.jobCategories());
        user.changePersonalDetails(dto.birthDate(), lists.city());
        user.changeTechnologies(lists.technologies());
        user.changeGithubUsername(dto.githubUsername());
        if (cv != null && !cv.isEmpty()) {
            // Πρώτα όλοι οι έλεγχοι και ο κωδικός· το αρχείο γράφεται τελευταίο, και σβήνεται αν δεν περάσει το commit.
            try {
                user.changeCv(uploadedFiles.replaceCv(null, cv));
            } catch (EntityInvalidStateException e) {
                throw new IllegalStateException("A new candidate must be able to keep a CV", e);
            }
        }
        user = userRepository.save(user);
        if (identity != null) {
            oauthLoginService.signedUp(dto.identityToken(), identity, user);
        }
        loginHistory.record(user, LoginEvent.SIGNUP, client);
        events.publishEvent(new ProfilePhotoWanted(user.getUuid(), user.getEmail(),
                identity == null ? null : identity.pictureUrl()));
        // Το email καλωσορίσματος φεύγει μετά το commit, από τον WelcomeMailer.
        events.publishEvent(new CandidateRegistered(user.getUuid(), user.getEmail(), user.getFirstname(),
                user.getUsername(),
                user.getJobCategories().stream().map(category -> category.nameIn(dto.language())).toList(), dto.language()));

        log.info("Candidate registered uuid={}", user.getUuid());
        return mapper.mapToUserReadOnlyDTO(user);
    }

    @Override
    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, EntityInvalidArgumentException.class,
            VerificationException.class })
    public VerificationStartedDTO startEmployerSignup(EmployerSignupDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        checkEmployer(dto);
        return verificationService.issue(VerificationPurpose.SIGNUP, dto.email(), null, true, dto.language(), client);
    }

    @Override
    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, EntityInvalidArgumentException.class,
            VerificationException.class })
    public UserReadOnlyDTO registerEmployer(EmployerRegisterDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException {
        CodeListValue city = checkEmployer(dto.details());
        ProviderProfile identity = proveEmail(dto.verificationToken(), dto.identityToken(), dto.email());

        User user = userRepository.save(new User(dto.username(), dto.email(), passwordHash(dto.password()),
                dto.firstname(), dto.lastname(), Role.RECRUITER));
        if (identity != null) {
            oauthLoginService.signedUp(dto.identityToken(), identity, user);
        }
        // Όποιος γράφει την εταιρεία γίνεται ο πρώτος Head of HR της.
        Company company = companyRepository.save(Company.registered(normalizeName(dto.companyName()), dto.vatNumber(),
                city, dto.website()));
        recruiterProfileRepository.save(new RecruiterProfile(user, company, true));
        loginHistory.record(user, LoginEvent.SIGNUP, client);
        events.publishEvent(new ProfilePhotoWanted(user.getUuid(), user.getEmail(),
                identity == null ? null : identity.pictureUrl()));

        log.info("Employer registered uuid={} company id={}", user.getUuid(), company.getId());
        return mapper.mapToUserReadOnlyDTO(user);
    }

    // Το email αποδεικνύεται με τον κωδικό του email, ή με τη σύνδεση στο Google / GitHub· τότε επιστρέφει
    // ποιος είναι ο λογαριασμός του παρόχου, για να μπει στον νέο χρήστη.
    private ProviderProfile proveEmail(String verificationToken, String identityToken, String email)
            throws VerificationException {
        if (identityToken != null && !identityToken.isBlank()) {
            return oauthLoginService.signupProfile(identityToken, email);
        }
        verificationService.consume(verificationToken, VerificationPurpose.SIGNUP, email);
        return null;
    }

    // Χωρίς κωδικό (εγγραφή με πάροχο): ο χρήστης ορίζει τον πρώτο του από τον λογαριασμό.
    private String passwordHash(String password) {
        return password == null ? null : passwordEncoder.encode(password);
    }

    @Override
    @Transactional(rollbackFor = { EntityAlreadyExistsException.class, EntityInvalidArgumentException.class })
    public UserReadOnlyDTO createRecruiter(RecruiterInsertDTO dto)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException {
        ensureUsernameIsFree(dto.username());
        ensureEmailIsFree(dto.email());
        Company company = companyRepository.findById(dto.companyId())
                .orElseThrow(() -> new EntityInvalidArgumentException("Company",
                        "Company " + dto.companyId() + " does not exist"));

        // Εταιρεία χωρίς recruiters (π.χ. του admin): ο πρώτος γίνεται Head of HR, ώστε να υπάρχει πάντα ένας.
        boolean first = !recruiterProfileRepository.existsByCompany(company);
        User user = userRepository.save(new User(dto.username(), dto.email(), passwordEncoder.encode(dto.password()),
                dto.firstname(), dto.lastname(), Role.RECRUITER));
        recruiterProfileRepository.save(new RecruiterProfile(user, company, first));
        events.publishEvent(new ProfilePhotoWanted(user.getUuid(), user.getEmail(), null));

        log.info("Recruiter created uuid={} company id={} hr={}", user.getUuid(), company.getId(), first);
        return mapper.mapToUserReadOnlyDTO(user);
    }

    // Head of HR

    @Override
    @Transactional(readOnly = true)
    public List<CompanyRecruiterDTO> getCompanyRecruiters(Long companyId, User viewer)
            throws EntityNotFoundException, EntityNotAuthorizedException {
        Company company = findCompany(companyId);
        boolean member = recruiterProfileRepository.findByUser(viewer)
                .map(profile -> profile.belongsTo(company)).orElse(false);
        if (!viewer.hasRole(Role.ADMIN) && !member) {
            throw new EntityNotAuthorizedException("Recruiters",
                    "User " + viewer.getUuid() + " cannot see the recruiters of company " + companyId);
        }
        return recruiterProfileRepository.findAllByCompanyOrderByIdAsc(company).stream()
                .map(mapper::mapToCompanyRecruiterDTO).toList();
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityNotAuthorizedException.class,
            EntityAlreadyExistsException.class })
    public CompanyRecruiterDTO createCompanyRecruiter(Long companyId, CompanyRecruiterInsertDTO dto, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityAlreadyExistsException {
        Company company = requireHrOf(companyId, actor);
        ensureUsernameIsFree(dto.username());
        ensureEmailIsFree(dto.email());

        User user = userRepository.save(new User(dto.username(), dto.email(), passwordEncoder.encode(dto.password()),
                dto.firstname(), dto.lastname(), Role.RECRUITER));
        RecruiterProfile profile = recruiterProfileRepository.save(new RecruiterProfile(user, company, false));

        log.info("Recruiter created uuid={} company id={} by uuid={}", user.getUuid(), companyId, actor.getUuid());
        return mapper.mapToCompanyRecruiterDTO(profile);
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityNotAuthorizedException.class,
            EntityInvalidArgumentException.class })
    public CompanyRecruiterDTO setHr(Long companyId, UUID recruiterUuid, boolean hr, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidArgumentException {
        Company company = requireHrOf(companyId, actor);
        RecruiterProfile profile = recruiterProfileRepository.findByUserUuid(recruiterUuid)
                .filter(found -> found.belongsTo(company))
                .orElseThrow(() -> new EntityNotFoundException("User",
                        "Recruiter " + recruiterUuid + " not found in company " + companyId));
        if (!hr && profile.isHr()) {
            ensureAnotherActiveHr(profile);
        }
        profile.changeHr(hr);

        log.info("Recruiter uuid={} hr={} by uuid={}", recruiterUuid, hr, actor.getUuid());
        return mapper.mapToCompanyRecruiterDTO(profile);
    }

    // Ο admin, ή ο Head of HR της ίδιας εταιρείας.
    private Company requireHrOf(Long companyId, User actor) throws EntityNotFoundException, EntityNotAuthorizedException {
        Company company = findCompany(companyId);
        if (actor.hasRole(Role.ADMIN)) {
            return company;
        }
        boolean hr = recruiterProfileRepository.findByUser(actor)
                .map(profile -> profile.isHr() && profile.belongsTo(company)).orElse(false);
        if (!hr) {
            throw new EntityNotAuthorizedException("HeadOfHr",
                    "User " + actor.getUuid() + " is not the Head of HR of company " + companyId);
        }
        return company;
    }

    // Κάθε εταιρεία κρατά τουλάχιστον έναν ενεργό Head of HR. Πρώτα κλειδώνει την εταιρεία (V35): δύο ταυτόχρονες
    // αφαιρέσεις βλέπουν η καθεμία τον άλλον ως Head of HR, και χωρίς κλείδωμα θα περνούσαν και οι δύο.
    private void ensureAnotherActiveHr(RecruiterProfile leaving) throws EntityInvalidArgumentException {
        // Ρητό lock στην ίδια την οντότητα: η εταιρεία είναι συνήθως ήδη φορτωμένη (requireHrOf), και ένα query
        // με @Lock δεν ανεβάζει τότε την έκδοσή της.
        entityManager.lock(leaving.getCompany(), LockModeType.OPTIMISTIC_FORCE_INCREMENT);
        boolean another = recruiterProfileRepository.findAllByCompanyOrderByIdAsc(leaving.getCompany()).stream()
                .anyMatch(other -> !other.equals(leaving) && other.isHr() && other.getUser().isActive());
        if (!another) {
            throw new EntityInvalidArgumentException("HeadOfHr",
                    "Company " + leaving.getCompany().getId() + " needs at least one active Head of HR");
        }
    }

    private Company findCompany(Long id) throws EntityNotFoundException {
        return companyRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Company", "Company " + id + " not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public PageDTO<UserReadOnlyDTO> getUsers(Role role, String text, Pageable pageable) {
        Page<User> users;
        if (text != null && !text.isBlank()) {
            String pattern = "%" + text.strip().toLowerCase(Locale.ROOT)
                    .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            users = userRepository.search(User.SYSTEM_ID, role, pattern, pageable);
        } else {
            users = role == null
                    ? userRepository.findAllByIdNot(User.SYSTEM_ID, pageable)
                    : userRepository.findAllByRolesRole(role, pageable);
        }
        return PageDTO.of(users.map(mapper::mapToUserReadOnlyDTO));
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityInvalidArgumentException.class })
    public UserReadOnlyDTO setAdmin(UUID uuid, boolean admin, User actor)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        User user = findAccount(uuid);

        // Ο admin δεν αλλάζει το δικό του δικαίωμα, ώστε να μένει πάντα τουλάχιστον ένας.
        if (user.equals(actor)) {
            throw new EntityInvalidArgumentException("Admin", "You cannot change your own administrator right");
        }
        if (admin) {
            user.grantAdmin();
        } else {
            try {
                user.revokeAdmin();
            } catch (EntityInvalidStateException e) {
                throw new EntityInvalidArgumentException("Admin", e.getMessage());
            }
        }
        log.info("User uuid={} admin={} by admin uuid={}", uuid, admin, actor.getUuid());
        return mapper.mapToUserReadOnlyDTO(user);
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityInvalidArgumentException.class })
    public UserReadOnlyDTO setActive(UUID uuid, boolean active, User actor)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        User user = findAccount(uuid);

        if (!active && user.equals(actor)) {
            throw new EntityInvalidArgumentException("User", "You cannot deactivate your own account");
        }
        RecruiterProfile profile = user.getRecruiterProfile();
        if (!active && profile != null && profile.isHr() && user.isActive()) {
            ensureAnotherActiveHr(profile);
        }

        if (active) {
            user.activate();
        } else {
            user.deactivate();
            events.publishEvent(new ChatEvents.Disconnect(user.getId()));
        }
        log.info("User uuid={} active={} by admin uuid={}", uuid, active, actor.getUuid());
        return mapper.mapToUserReadOnlyDTO(user);
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityInvalidStateException.class })
    public void deleteUser(UUID uuid, User actor) throws EntityNotFoundException, EntityInvalidStateException {
        User user = findAccount(uuid);
        // Πρώτα απενεργοποίηση: έτσι ισχύουν ήδη οι κανόνες της (όχι ο εαυτός του, όχι ο τελευταίος Head of HR).
        if (user.isActive() || user.equals(actor)) {
            throw new EntityInvalidStateException("User", "Deactivate the account before deleting it");
        }
        accountEraser.erase(user, actor);
        events.publishEvent(new ChatEvents.Disconnect(user.getId()));
        log.info("User uuid={} deleted by admin uuid={}", uuid, actor.getUuid());
    }

    private User findAccount(UUID uuid) throws EntityNotFoundException {
        return userRepository.findByUuid(uuid)
                .filter(found -> !found.isSystem() && !found.isDeleted())
                .orElseThrow(() -> new EntityNotFoundException("User", "User " + uuid + " not found"));
    }

    // Μια εταιρεία γράφεται μία φορά. Ίδιο ΑΦΜ, ή ίδιο όνομα χωρίς ΑΦΜ (παλιά εταιρεία): ο λογαριασμός
    // ζητιέται από τον Head of HR της. Ίδιο όνομα με άλλο ΑΦΜ: άλλη εταιρεία με το ίδιο όνομα.
    private CodeListValue checkEmployer(EmployerSignupDTO dto)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException {
        ensureUsernameIsFree(dto.username());
        ensureEmailIsFree(dto.email());
        CodeListValue city = codeListService.requireActiveValue(dto.cityId(), CodeLists.CITY, "City");

        if (companyRepository.findByVatNumber(dto.vatNumber()).isPresent()) {
            throw registered(dto.vatNumber());
        }
        Company byName = companyRepository.findByNameIgnoreCase(normalizeName(dto.companyName())).orElse(null);
        if (byName != null) {
            if (byName.getVatNumber() == null) {
                throw registered(byName.getName());
            }
            throw new EntityAlreadyExistsException("Company", "Company " + dto.companyName()
                    + " is registered with another tax number");
        }
        return city;
    }

    private static EntityAlreadyExistsException registered(String company) {
        return new EntityAlreadyExistsException("RegisteredCompany",
                "Company " + company + " is already registered; ask its Head of HR for an account");
    }

    private static String normalizeName(String name) {
        return name.strip().replaceAll("\\s+", " ");
    }

    private record CandidateLists(CodeListValue employmentStatus, List<CodeListValue> jobCategories,
                                  CodeListValue city, List<TechnologySkill> technologies) {
    }

    private CandidateLists checkCandidate(String username, String email, Long employmentStatusId,
                                          List<Long> jobCategoryIds, LocalDate birthDate, Long cityId,
                                          List<TechnologySkillInsertDTO> technologies)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException {
        ensureUsernameIsFree(username);
        ensureEmailIsFree(email);
        // Όλα τα στοιχεία του προφίλ είναι προαιρετικά· ό,τι δόθηκε όμως ελέγχεται.
        CodeListValue employmentStatus = employmentStatusId == null ? null
                : codeListService.requireActiveValue(employmentStatusId, CodeLists.EMPLOYMENT_STATUS, "EmploymentStatus");
        List<CodeListValue> categories = new ArrayList<>();
        for (Long id : jobCategoryIds == null ? List.<Long>of() : jobCategoryIds.stream().distinct().toList()) {
            categories.add(codeListService.requireActiveValue(id, CodeLists.JOB_CATEGORY, "JobCategory"));
        }
        if (birthDate != null && !User.isOfAllowedAge(birthDate, LocalDate.now(clock))) {
            throw new EntityInvalidArgumentException("BirthDate", "A candidate must be " + User.MIN_AGE + " or older");
        }
        CodeListValue city = cityId == null ? null : codeListService.requireActiveValue(cityId, CodeLists.CITY, "City");
        List<TechnologySkill> skills = technologyChoices.skills(technologies, true, List.of());
        return new CandidateLists(employmentStatus, categories, city, skills);
    }

    private void ensureUsernameIsFree(String username) throws EntityAlreadyExistsException {
        if (userRepository.existsByCredentialUsername(User.normalizeUsername(username))) {
            throw new EntityAlreadyExistsException("Username", "Username " + username + " is already taken");
        }
    }

    private void ensureEmailIsFree(String email) throws EntityAlreadyExistsException {
        if (userRepository.existsByDetailsEmail(User.normalizeEmail(email))) {
            throw new EntityAlreadyExistsException("Email", "Email " + email + " is already registered");
        }
    }
}
