package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.AppGenericException;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ApplicationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.ApplicationSummaryDTO;
import gr.aueb.cf.galaxis.dto.InterviewInsertDTO;
import gr.aueb.cf.galaxis.dto.JobStatsDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ApplicationAction.Side;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.Interview;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.ApplicationRepository;
import gr.aueb.cf.galaxis.repository.ApplicationRepository.StatusCount;
import gr.aueb.cf.galaxis.repository.JobPostingRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import gr.aueb.cf.galaxis.specification.JobSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ApplicationService implements IApplicationService {
    private static final String CODE = "Application";

    private final ApplicationRepository applicationRepository;
    private final JobPostingRepository postingRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final UserRepository userRepository;
    private final IFileStorageService fileStorageService;
    private final Notifier notifier;
    private final Mapper mapper;
    private final Clock clock;

    // αίτηση

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO apply(UUID postingUuid, MultipartFile cv, String coverLetter, User candidate)
            throws EntityNotFoundException, EntityAlreadyExistsException, EntityNotAuthorizedException,
            EntityInvalidStateException, EntityInvalidArgumentException {
        JobPosting posting = postingRepository
                .findOne(JobSpecification.visibleTo(candidate, null).and(JobSpecification.hasUuid(postingUuid)))
                .orElseThrow(() -> postingNotFound(postingUuid));
        if (applicationRepository.existsByPostingAndCandidate(posting, candidate)) {
            throw alreadyApplied();
        }

        StoredFile stored = cv != null && !cv.isEmpty() ? fileStorageService.storeCv(cv) : copyOfAccountCv(candidate);
        deleteUnlessCommitted(stored);

        Application application = Application.apply(candidate, posting, stored, coverLetter, today());
        try {
            applicationRepository.save(application);
        } catch (DataIntegrityViolationException e) {
            throw alreadyApplied();
        }
        notifier.applicationSubmitted(application);

        log.info("Application submitted uuid={} posting={} candidate={}",
                application.getUuid(), postingUuid, candidate.getUuid());
        return mapper.mapToApplicationReadOnlyDTO(application, Side.CANDIDATE);
    }

    // ανάγνωση

    @Override
    @Transactional(readOnly = true)
    public PageDTO<ApplicationSummaryDTO> getMyApplications(User candidate, Pageable pageable) {
        return PageDTO.of(applicationRepository.findAllByCandidate(candidate, pageable)
                .map(mapper::mapToApplicationSummaryDTO));
    }

    @Override
    @Transactional(readOnly = true)
    public PageDTO<ApplicationSummaryDTO> getPostingApplications(UUID postingUuid, ApplicationStatus status,
                                                                 Pageable pageable, User recruiter)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        JobPosting posting = companyPosting(postingUuid, recruiter);
        Page<Application> page = status == null
                ? applicationRepository.findAllByPosting(posting, pageable)
                : applicationRepository.findAllByPostingAndStatus(posting, status, pageable);
        return PageDTO.of(page.map(mapper::mapToApplicationSummaryDTO));
    }

    @Override
    @Transactional(readOnly = true)
    public ApplicationReadOnlyDTO getApplication(UUID uuid, User viewer) throws EntityNotFoundException {
        Application application = applicationRepository.findDetailedByUuid(uuid).orElseThrow(() -> notFound(uuid));
        return mapper.mapToApplicationReadOnlyDTO(application, sideOf(application, viewer));
    }

    @Override
    @Transactional(readOnly = true)
    public CvDownload getCv(UUID uuid, User viewer) throws EntityNotFoundException {
        Application application = applicationRepository.findByUuid(uuid).orElseThrow(() -> notFound(uuid));
        sideOf(application, viewer);

        StoredFile cv = application.getCv();
        if (cv == null) {
            throw new EntityNotFoundException("Cv", "The CV of application " + uuid + " was deleted with the account");
        }
        log.info("CV downloaded application={} by user={}", uuid, viewer.getUuid());
        return new CvDownload(cv.fileName(), cv.sizeBytes(), fileStorageService.load(cv.storagePath()));
    }

    @Override
    @Transactional(readOnly = true)
    public JobStatsDTO getStats(UUID postingUuid, User recruiter)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        JobPosting posting = companyPosting(postingUuid, recruiter);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (ApplicationStatus status : ApplicationStatus.values()) {
            byStatus.put(status.name(), 0L);
        }
        long total = 0;
        for (StatusCount count : applicationRepository.countByStatus(posting)) {
            byStatus.put(count.getStatus().name(), count.getTotal());
            total += count.getTotal();
        }
        long hired = byStatus.get(ApplicationStatus.HIRED.name());
        long openOffers = byStatus.get(ApplicationStatus.OFFERED.name());
        return new JobStatsDTO(posting.getUuid().toString(), posting.getStatus().name(), posting.getOpenings(),
                hired, openOffers, Math.max(0, posting.getOpenings() - hired - openOffers), total, byStatus);
    }

    // ενέργειες της εταιρείας

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO screen(UUID uuid, String comment, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        RecruiterProfile profile = requireProfile(actor);
        Application application = companyApplication(uuid, profile);
        application.screen(profile, comment);
        notifier.statusChanged(application, null);
        return done(application, Side.COMPANY, "screened");
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO scheduleInterview(UUID uuid, InterviewInsertDTO dto, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        RecruiterProfile profile = requireProfile(actor);
        Application application = companyApplication(uuid, profile);
        Interview interview = application.scheduleInterview(profile, dto.scheduledAt(), blankToNull(dto.location()),
                blankToNull(dto.notes()), clock.instant());
        // η συνέντευξη γράφεται πρώτα, ώστε η ειδοποίηση να δείχνει σε αυτήν
        applicationRepository.flush();
        notifier.statusChanged(application, interview);
        return done(application, Side.COMPANY, "interview scheduled");
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO makeOffer(UUID uuid, String comment, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        RecruiterProfile profile = requireProfile(actor);
        Application application = companyApplication(uuid, profile);
        JobPosting posting = lockPosting(application);
        long hired = applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.HIRED);
        long openOffers = applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.OFFERED);

        application.makeOffer(profile, hired, openOffers, comment);
        notifier.statusChanged(application, null);
        return done(application, Side.COMPANY, "offered");
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO reject(UUID uuid, String comment, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        RecruiterProfile profile = requireProfile(actor);
        Application application = companyApplication(uuid, profile);
        application.reject(profile, comment);
        notifier.statusChanged(application, null);
        return done(application, Side.COMPANY, "rejected");
    }

    // ενέργειες του υποψηφίου

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO acceptOffer(UUID uuid, String comment, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        Application application = candidateApplication(uuid, actor);
        JobPosting posting = lockPosting(application);
        long hired = applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.HIRED) + 1;

        application.acceptOffer(actor, comment);
        notifier.statusChanged(application, null);
        posting.refreshAvailability(hired);
        if (hired >= posting.getOpenings()) {
            rejectRemainingApplications(posting);
            notifier.postingFilled(posting);
        }
        return done(application, Side.CANDIDATE, "accepted the offer");
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO declineOffer(UUID uuid, String comment, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        Application application = candidateApplication(uuid, actor);
        lockPosting(application);
        application.declineOffer(actor, comment);
        notifier.statusChanged(application, null);
        return done(application, Side.CANDIDATE, "declined the offer");
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ApplicationReadOnlyDTO withdraw(UUID uuid, String comment, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        Application application = candidateApplication(uuid, actor);
        application.withdraw(actor, comment);
        notifier.statusChanged(application, null);
        return done(application, Side.CANDIDATE, "withdrawn");
    }

    // βοηθητικά

    private Side sideOf(Application application, User viewer) throws EntityNotFoundException {
        if (application.isCandidate(viewer)) {
            return Side.CANDIDATE;
        }
        Company company = companyOf(viewer);
        if (company != null && application.getCompany().equals(company)) {
            return Side.COMPANY;
        }
        throw notFound(application.getUuid());
    }

    private Application companyApplication(UUID uuid, RecruiterProfile profile) throws EntityNotFoundException {
        Application application = applicationRepository.findByUuid(uuid).orElseThrow(() -> notFound(uuid));
        if (!application.getCompany().equals(profile.getCompany())) {
            throw notFound(uuid);
        }
        return application;
    }

    private Application candidateApplication(UUID uuid, User actor) throws EntityNotFoundException {
        Application application = applicationRepository.findByUuid(uuid).orElseThrow(() -> notFound(uuid));
        if (!application.isCandidate(actor)) {
            throw notFound(uuid);
        }
        return application;
    }

    private JobPosting lockPosting(Application application) {
        Long postingId = application.getPosting().getId();
        return postingRepository.findLockedById(postingId).orElseThrow();
    }

    private JobPosting companyPosting(UUID postingUuid, User recruiter)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        RecruiterProfile profile = requireProfile(recruiter);
        JobPosting posting = postingRepository.findByUuid(postingUuid).orElseThrow(() -> postingNotFound(postingUuid));
        if (!posting.isManagedBy(profile)) {
            throw new EntityNotAuthorizedException(CODE, "Only recruiters of the hiring company can see its applications");
        }
        return posting;
    }

    private void rejectRemainingApplications(JobPosting posting) {
        for (Application application : applicationRepository.findAllByPostingAndStatusIn(posting, ApplicationStatus.ACTIVE)) {
            application.rejectBecausePositionFilled();
            notifier.closedBecauseFilled(application);
        }
        log.info("Job posting uuid={} is filled; remaining applications rejected", posting.getUuid());
    }

    // Χωρίς αρχείο στην αίτηση, πάει το βιογραφικό του λογαριασμού, σε δικό της αντίγραφο.
    private StoredFile copyOfAccountCv(User candidate) throws EntityInvalidArgumentException, EntityNotFoundException {
        StoredFile accountCv = userRepository.findByUuid(candidate.getUuid()).map(User::getCv).orElse(null);
        if (accountCv == null) {
            throw new EntityInvalidArgumentException("Cv", "A CV is required");
        }
        return fileStorageService.copyCv(accountCv);
    }

    private void deleteUnlessCommitted(StoredFile stored) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    fileStorageService.delete(stored.storagePath());
                }
            }
        });
    }

    private ApplicationReadOnlyDTO done(Application application, Side side, String what) {
        log.info("Application uuid={} {}; status={}", application.getUuid(), what, application.getStatus());
        return mapper.mapToApplicationReadOnlyDTO(application, side);
    }

    private RecruiterProfile requireProfile(User user) throws EntityInvalidStateException {
        return recruiterProfileRepository.findByUser(user)
                .orElseThrow(() -> new EntityInvalidStateException("RecruiterProfile",
                        "Your account is not linked to a company; ask an administrator"));
    }

    private Company companyOf(User user) {
        if (!user.hasRole(Role.RECRUITER)) {
            return null;
        }
        return recruiterProfileRepository.findByUser(user)
                .map(RecruiterProfile::getCompany)
                .orElse(null);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static EntityAlreadyExistsException alreadyApplied() {
        return new EntityAlreadyExistsException(CODE, "You have already applied for this job");
    }

    private static EntityNotFoundException notFound(UUID uuid) {
        return new EntityNotFoundException(CODE, "Application " + uuid + " not found");
    }

    private static EntityNotFoundException postingNotFound(UUID uuid) {
        return new EntityNotFoundException("JobPosting", "Job posting " + uuid + " not found");
    }
}
