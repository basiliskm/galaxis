package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.AppGenericException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.core.filters.JobFilters;
import gr.aueb.cf.galaxis.dto.JobPostingInsertDTO;
import gr.aueb.cf.galaxis.dto.JobPostingReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.JobPostingTechnology;
import gr.aueb.cf.galaxis.model.JobPostingDetails;
import gr.aueb.cf.galaxis.model.JobPostingStatus;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.ApplicationRepository;
import gr.aueb.cf.galaxis.repository.JobPostingRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.specification.JobSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class JobPostingService implements IJobPostingService {
    private final JobPostingRepository postingRepository;
    private final ApplicationRepository applicationRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final ICodeListService codeListService;
    private final Mapper mapper;
    private final Clock clock;
    private final TechnologyChoices technologyChoices;

    @Override
    @Transactional(readOnly = true)
    public PageDTO<JobPostingReadOnlyDTO> getJobs(JobFilters filters, Pageable pageable, User viewer) {
        LocalDate today = today();
        Company company = companyOf(viewer);
        return PageDTO.of(postingRepository
                .findAll(JobSpecification.build(filters, viewer, company), sortable(pageable))
                .map(posting -> mapper.mapToJobPostingReadOnlyDTO(posting, today, company)));
    }

    @Override
    @Transactional(readOnly = true)
    public JobPostingReadOnlyDTO getJob(UUID uuid, User viewer) throws EntityNotFoundException {
        Company company = companyOf(viewer);
        JobPosting posting = postingRepository.findOne(JobSpecification.visibleTo(viewer, company)
                        .and(JobSpecification.hasUuid(uuid)))
                .orElseThrow(() -> notFound(uuid));
        JobPostingReadOnlyDTO dto = mapper.mapToJobPostingReadOnlyDTO(posting, today(), company);
        if (!viewer.hasRole(Role.CANDIDATE)) {
            return dto;
        }
        return applicationRepository.findByPostingAndCandidate(posting, viewer)
                .map(application -> dto.withMyApplication(mapper.mapToApplicationRefDTO(application)))
                .orElse(dto);
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public JobPostingReadOnlyDTO createJob(JobPostingInsertDTO dto, User recruiter)
            throws EntityNotAuthorizedException, EntityInvalidArgumentException, EntityInvalidStateException {
        RecruiterProfile profile = requireProfile(recruiter);
        JobPosting posting = JobPosting.create(profile, toDetails(dto));
        posting.changeTechnologies(technologyChoices.skills(dto.technologies(), false, List.of()));
        postingRepository.save(posting);

        log.info("Job posting created uuid={} by recruiter uuid={}", posting.getUuid(), recruiter.getUuid());
        return mapper.mapToJobPostingReadOnlyDTO(posting, today(), profile.getCompany());
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public JobPostingReadOnlyDTO updateJob(UUID uuid, JobPostingInsertDTO dto, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        RecruiterProfile profile = requireProfile(actor);
        JobPosting posting = postingRepository.findLockedByUuid(uuid).orElseThrow(() -> notFound(uuid));
        long hired = applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.HIRED);
        long openOffers = applicationRepository.countByPostingAndStatus(posting, ApplicationStatus.OFFERED);

        posting.update(profile, toDetails(dto), hired, openOffers);
        posting.changeTechnologies(technologyChoices.skills(dto.technologies(), false,
                posting.getTechnologies().stream().map(JobPostingTechnology::getTechnology).toList()));
        if (posting.getStatus() == JobPostingStatus.FILLED) {
            rejectRemainingApplications(posting);
        }

        log.info("Job posting updated uuid={}", uuid);
        return mapper.mapToJobPostingReadOnlyDTO(posting, today(), profile.getCompany());
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public JobPostingReadOnlyDTO publishJob(UUID uuid, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        JobPosting posting = findPosting(uuid);
        RecruiterProfile profile = requireProfile(actor);
        posting.publish(profile, today());

        log.info("Job posting published uuid={}", uuid);
        return mapper.mapToJobPostingReadOnlyDTO(posting, today(), profile.getCompany());
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public JobPostingReadOnlyDTO closeJob(UUID uuid, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        JobPosting posting = findPosting(uuid);
        RecruiterProfile profile = recruiterProfileRepository.findByUser(actor).orElse(null);
        posting.close(actor, profile);

        log.info("Job posting closed uuid={} by user uuid={}", uuid, actor.getUuid());
        return mapper.mapToJobPostingReadOnlyDTO(posting, today(), profile == null ? null : profile.getCompany());
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public void deleteJob(UUID uuid, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        JobPosting posting = findPosting(uuid);
        posting.ensureCanBeDeleted(requireProfile(actor));
        postingRepository.delete(posting);

        log.info("Job posting deleted uuid={}", uuid);
    }

    // βοηθητικά

    private void rejectRemainingApplications(JobPosting posting) {
        applicationRepository.findAllByPostingAndStatusIn(posting, ApplicationStatus.ACTIVE)
                .forEach(Application::rejectBecausePositionFilled);
        log.info("Job posting uuid={} is filled; remaining applications rejected", posting.getUuid());
    }

    private JobPosting findPosting(UUID uuid) throws EntityNotFoundException {
        return postingRepository.findByUuid(uuid).orElseThrow(() -> notFound(uuid));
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

    private JobPostingDetails toDetails(JobPostingInsertDTO dto) throws EntityInvalidArgumentException {
        CodeListValue category = codeListService.requireActiveValue(dto.categoryId(), CodeLists.JOB_CATEGORY, "Category");
        CodeListValue city = dto.cityId() == null ? null
                : codeListService.requireActiveValue(dto.cityId(), CodeLists.CITY, "City");
        return new JobPostingDetails(dto.title(), dto.description(), category, city, dto.workMode(),
                dto.employmentType(), dto.experienceLevel(), dto.salaryMin(), dto.salaryMax(), dto.openings(), dto.applicationDeadline());
    }

    // Η σελίδα ταξινομεί μόνο με αυτά τα πεδία. Αγγελίες χωρίς μισθό ή προθεσμία πάνε στο τέλος, και στο
    // τέλος της ταξινόμησης μπαίνει το id, ώστε μια αγγελία να μην εμφανίζεται σε δύο σελίδες.
    private static final Set<String> SORTABLE = Set.of("createdAt", "title", "salaryMax", "applicationDeadline");

    public static Pageable sortable(Pageable pageable) {
        List<Sort.Order> orders = pageable.getSort().stream()
                .filter(order -> SORTABLE.contains(order.getProperty()))
                .map(Sort.Order::nullsLast)
                .toList();
        Sort sort = (orders.isEmpty() ? Sort.by(Sort.Direction.DESC, "createdAt") : Sort.by(orders))
                .and(Sort.by(Sort.Direction.DESC, "id"));
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static EntityNotFoundException notFound(UUID uuid) {
        return new EntityNotFoundException("JobPosting", "Job posting " + uuid + " not found");
    }
}
