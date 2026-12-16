package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.AccountUpdateDTO;
import gr.aueb.cf.galaxis.dto.AccountPreferencesDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.TechnologySkill;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.UserTechnology;
import gr.aueb.cf.galaxis.repository.CodeListValueRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Slf4j
public class AccountService implements IAccountService {
    private final UserRepository userRepository;
    private final UploadedFiles uploadedFiles;
    private final IFileStorageService fileStorageService;
    private final Mapper mapper;
    private final CodeListValueRepository codeListValueRepository;
    private final TechnologyChoices technologyChoices;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityInvalidArgumentException.class })
    public UserReadOnlyDTO changeAvatar(User viewer, MultipartFile file)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        User user = me(viewer);
        user.changeAvatar(uploadedFiles.replaceImage(user.getAvatarPath(), file, "Avatar"));
        log.info("Avatar changed for {}", user.getUuid());
        return mapper.mapToUserReadOnlyDTO(userRepository.saveAndFlush(user));
    }

    @Override
    @Transactional(rollbackFor = EntityNotFoundException.class)
    public UserReadOnlyDTO changePreferences(User viewer, AccountPreferencesDTO dto) throws EntityNotFoundException {
        User user = me(viewer);
        if (dto.language() != null) {
            user.changeLanguage(dto.language());
        }
        if (dto.emailNotifications() != null) {
            user.changeEmailNotifications(dto.emailNotifications());
            log.info("Email notifications {} for {}", dto.emailNotifications() ? "on" : "off", user.getUuid());
        }
        return mapper.mapToUserReadOnlyDTO(userRepository.saveAndFlush(user));
    }

    @Override
    @Transactional(rollbackFor = EntityNotFoundException.class)
    public UserReadOnlyDTO removeAvatar(User viewer) throws EntityNotFoundException {
        User user = me(viewer);
        uploadedFiles.remove(user.getAvatarPath());
        user.changeAvatar(null);
        return mapper.mapToUserReadOnlyDTO(userRepository.saveAndFlush(user));
    }

    // βιογραφικό

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityInvalidArgumentException.class,
            EntityInvalidStateException.class })
    public UserReadOnlyDTO changeCv(User viewer, MultipartFile file)
            throws EntityNotFoundException, EntityInvalidArgumentException, EntityInvalidStateException {
        User user = me(viewer);
        user.changeCv(uploadedFiles.replaceCv(user.getCv(), file));
        log.info("CV changed for {}", user.getUuid());
        return mapper.mapToUserReadOnlyDTO(userRepository.saveAndFlush(user));
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityInvalidStateException.class })
    public UserReadOnlyDTO removeCv(User viewer) throws EntityNotFoundException, EntityInvalidStateException {
        User user = me(viewer);
        StoredFile cv = user.getCv();
        if (cv != null) {
            uploadedFiles.remove(cv.storagePath());
            user.changeCv(null);
            log.info("CV removed for {}", user.getUuid());
        }
        return mapper.mapToUserReadOnlyDTO(userRepository.saveAndFlush(user));
    }

    @Override
    @Transactional(readOnly = true)
    public CvDownload getCv(User viewer) throws EntityNotFoundException {
        StoredFile cv = me(viewer).getCv();
        if (cv == null) {
            throw new EntityNotFoundException("Cv", "There is no CV in your account");
        }
        return new CvDownload(cv.fileName(), cv.sizeBytes(), fileStorageService.load(cv.storagePath()));
    }

    // στοιχεία

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityInvalidArgumentException.class })
    public UserReadOnlyDTO update(User viewer, AccountUpdateDTO dto)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        User user = me(viewer);
        user.changeName(normalizeName(dto.firstname()), normalizeName(dto.lastname()));
        if (user.getType() == Role.CANDIDATE) {
            List<Long> categoryIds = dto.jobCategoryIds() == null ? List.of() : dto.jobCategoryIds().stream().distinct().toList();
            // Όλα τα στοιχεία του προφίλ είναι προαιρετικά· ό,τι δόθηκε όμως ελέγχεται.
            if (categoryIds.size() > User.MAX_JOB_CATEGORIES) {
                throw new EntityInvalidArgumentException("JobCategory", "A candidate has at most 3 specialties");
            }
            CodeListValue status = dto.employmentStatusId() == null ? null : value(dto.employmentStatusId(), CodeLists.EMPLOYMENT_STATUS, "EmploymentStatus",
                    user.getEmploymentStatus() == null ? List.of() : List.of(user.getEmploymentStatus()));
            List<CodeListValue> categories = new ArrayList<>();
            for (Long id : categoryIds) {
                categories.add(value(id, CodeLists.JOB_CATEGORY, "JobCategory", user.getJobCategories()));
            }
            user.changeProfile(status, categories);

            // Η ηλικία ελέγχεται μόνο σε νέα ημερομηνία: μια παλιά σωστή δεν γίνεται λάθος με τα χρόνια.
            if (dto.birthDate() != null && !Objects.equals(dto.birthDate(), user.getBirthDate())
                    && !User.isOfAllowedAge(dto.birthDate(), LocalDate.now(clock))) {
                throw new EntityInvalidArgumentException("BirthDate",
                        "A candidate must be " + User.MIN_AGE + " or older");
            }
            CodeListValue city = dto.cityId() == null ? null : value(dto.cityId(), CodeLists.CITY, "City",
                    user.getCity() == null ? List.of() : List.of(user.getCity()));
            List<TechnologySkill> skills = technologyChoices.skills(dto.technologies(), true,
                    user.getTechnologies().stream().map(UserTechnology::getTechnology).toList());
            user.changePersonalDetails(dto.birthDate(), city);
            user.changeTechnologies(skills);
            user.changeGithubUsername(dto.githubUsername());
        }
        log.info("Account {} updated", user.getUuid());
        return mapper.mapToUserReadOnlyDTO(userRepository.saveAndFlush(user));
    }

    // Μια τιμή που έγινε ανενεργή μένει σε όποιον την έχει ήδη.
    private CodeListValue value(Long id, String list, String field, List<CodeListValue> current)
            throws EntityInvalidArgumentException {
        CodeListValue value = id == null ? null : codeListValueRepository.findById(id).orElse(null);
        if (value == null || !value.belongsTo(list) || !(value.isActive() || current.contains(value))) {
            throw new EntityInvalidArgumentException(field, "Not an active value of list " + list + ": " + id);
        }
        return value;
    }

    private static String normalizeName(String name) {
        return name.strip().replaceAll("\\s+", " ");
    }

    private User me(User viewer) throws EntityNotFoundException {
        return userRepository.findByUuid(viewer.getUuid())
                .orElseThrow(() -> new EntityNotFoundException("User", "User " + viewer.getUuid() + " not found"));
    }
}
