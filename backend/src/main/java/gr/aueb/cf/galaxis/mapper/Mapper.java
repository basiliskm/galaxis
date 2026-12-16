package gr.aueb.cf.galaxis.mapper;

import gr.aueb.cf.galaxis.dto.ChatCompanyDTO;
import gr.aueb.cf.galaxis.dto.ChatPersonDTO;
import gr.aueb.cf.galaxis.dto.MessageFileDTO;
import gr.aueb.cf.galaxis.dto.MessageReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.NotificationReadOnlyDTO;
import gr.aueb.cf.galaxis.model.Notification;
import gr.aueb.cf.galaxis.model.Message;
import gr.aueb.cf.galaxis.dto.ApplicationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.ApplicationRefDTO;
import gr.aueb.cf.galaxis.dto.ApplicationSummaryDTO;
import gr.aueb.cf.galaxis.dto.CategoryReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.CodeListValueAdminDTO;
import gr.aueb.cf.galaxis.dto.CodeListValueDTO;
import gr.aueb.cf.galaxis.dto.CompanyJobDTO;
import gr.aueb.cf.galaxis.dto.CompanyProfileDTO;
import gr.aueb.cf.galaxis.dto.CompanyReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.InterviewReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.JobPostingReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.StatusChangeDTO;
import gr.aueb.cf.galaxis.dto.TechnologySkillDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.UserSummaryDTO;
import gr.aueb.cf.galaxis.dto.UserCompanyDTO;
import gr.aueb.cf.galaxis.dto.CompanyRecruiterDTO;
import gr.aueb.cf.galaxis.dto.SalaryCalculationDTO;
import gr.aueb.cf.galaxis.dto.SalaryRateYearDTO;
import gr.aueb.cf.galaxis.dto.SalaryTaxBracketDTO;
import gr.aueb.cf.galaxis.dto.SalaryTaxReductionDTO;
import gr.aueb.cf.galaxis.model.SalaryCalculation;
import gr.aueb.cf.galaxis.model.SalaryRateYear;
import gr.aueb.cf.galaxis.model.SalaryTaxBracket;
import gr.aueb.cf.galaxis.model.SalaryTaxReduction;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ApplicationAction;
import gr.aueb.cf.galaxis.model.ApplicationStatusChange;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.Interview;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.JobPostingTechnology;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.UserTechnology;
import gr.aueb.cf.galaxis.service.FileStorageService;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

@Component
public class Mapper {
    public UserReadOnlyDTO mapToUserReadOnlyDTO(User user) {
        return new UserReadOnlyDTO(
                user.getUuid().toString(),
                user.getUsername(),
                user.getEmail(),
                user.getFirstname(),
                user.getLastname(),
                user.getType() == null ? null : user.getType().name(),
                user.isAdmin(),
                user.isActive(),
                ucodeOf(user.getEmploymentStatus()),
                user.getJobCategories().stream().map(CodeListValue::getUcode).toList(),
                user.getBirthDate(),
                ucodeOf(user.getCity()),
                user.getTechnologies().stream().map(this::mapToTechnologySkillDTO).toList(),
                mapToUserCompanyDTO(user.getRecruiterProfile()),
                FileStorageService.imageName(user.getAvatarPath()),
                user.getCv() == null ? null : user.getCv().fileName(),
                user.getCv() == null ? null : user.getCv().sizeBytes(),
                user.getGithubUsername(),
                user.getCredential() != null && user.getCredential().hasPassword(),
                user.wantsEmailNotifications());
    }

    public UserCompanyDTO mapToUserCompanyDTO(RecruiterProfile profile) {
        if (profile == null) {
            return null;
        }
        Company company = profile.getCompany();
        return new UserCompanyDTO(company.getId(), company.getName(), profile.isHr());
    }

    public CompanyRecruiterDTO mapToCompanyRecruiterDTO(RecruiterProfile profile) {
        User user = profile.getUser();
        return new CompanyRecruiterDTO(user.getUuid().toString(), user.getFirstname(), user.getLastname(),
                user.getEmail(), user.getCreatedAt(), profile.isHr(), user.isActive());
    }

    public CodeListValueAdminDTO mapToCodeListValueAdminDTO(CodeListValue value, long uses) {
        return new CodeListValueAdminDTO(value.getId(), value.getUcode(), value.getDescription(), value.getDescriptionEl(),
                value.getIcon(), value.getMapX(), value.getMapY(), value.getParentId(), value.getDisplayOrder(),
                value.isActive(), uses);
    }

    public CodeListValueDTO mapToCodeListValueDTO(CodeListValue value) {
        return new CodeListValueDTO(value.getId(), value.getUcode(), value.getDescription(), value.getDescriptionEl(),
                value.getIcon(), value.getMapX(), value.getMapY(), value.getParentId());
    }

    public TechnologySkillDTO mapToTechnologySkillDTO(UserTechnology skill) {
        return new TechnologySkillDTO(mapToCodeListValueDTO(skill.getTechnology()), skill.getLevel());
    }

    public TechnologySkillDTO mapToTechnologySkillDTO(JobPostingTechnology skill) {
        return new TechnologySkillDTO(mapToCodeListValueDTO(skill.getTechnology()), skill.getMinLevel());
    }

    public ChatPersonDTO mapToChatPersonDTO(User user) {
        return user.isDeleted() ? new ChatPersonDTO(user.getUuid().toString(), null, null)
                : new ChatPersonDTO(user.getUuid().toString(), user.getFullName(),
                FileStorageService.imageName(user.getAvatarPath()));
    }

    // Το όνομα του υποψηφίου πάει μόνο στην εταιρεία· ο υποψήφιος ξέρει ποιος είναι.
    public NotificationReadOnlyDTO mapToNotificationReadOnlyDTO(Notification notification) {
        JobPosting posting = notification.getPosting();
        Application application = notification.getApplication();
        boolean forCompany = application != null && !application.isCandidate(notification.getUser());
        return new NotificationReadOnlyDTO(
                notification.getUuid().toString(),
                notification.getType().name(),
                notification.getStatus() == null ? null : notification.getStatus().name(),
                posting.getUuid().toString(),
                posting.getTitle(),
                mapToChatCompanyDTO(posting.getCompany()),
                application == null ? null : application.getUuid().toString(),
                forCompany ? mapToChatPersonDTO(application.getCandidate()) : null,
                notification.getInterview() == null ? null : notification.getInterview().getScheduledAt(),
                notification.getCreatedAt(),
                notification.isRead());
    }

    public ChatCompanyDTO mapToChatCompanyDTO(Company company) {
        return new ChatCompanyDTO(company.getId(), company.getName(), FileStorageService.imageName(company.getLogoPath()));
    }

    public MessageReadOnlyDTO mapToMessageReadOnlyDTO(Message message, User viewer) {
        StoredFile file = message.getFile();
        return new MessageReadOnlyDTO(message.getId(), message.getConversation().getUuid().toString(),
                message.getSender().getUuid().toString(), message.isFrom(viewer), message.getBody(),
                file == null ? null : new MessageFileDTO(file.fileName(), file.contentType(), file.sizeBytes()),
                message.getSentAt());
    }

    public UserSummaryDTO mapToUserSummaryDTO(User user) {
        // Διαγραμμένος λογαριασμός: χωρίς όνομα.
        return user == null ? null
                : new UserSummaryDTO(user.getUuid().toString(), user.isDeleted() ? null : user.getFullName());
    }

    public CompanyReadOnlyDTO mapToCompanyReadOnlyDTO(Company company) {
        return new CompanyReadOnlyDTO(company.getId(), company.getName(), company.getDescription(), company.getWebsite(),
                company.getCityIds(), FileStorageService.imageName(company.getLogoPath()));
    }

    public CompanyProfileDTO mapToCompanyProfileDTO(Company company, boolean editable, boolean manageRecruiters,
                                                    List<JobPosting> openJobs) {
        return new CompanyProfileDTO(company.getId(), company.getName(), company.getDescription(), company.getMission(),
                company.getWebsite(), company.getEmail(), company.getPhone(), company.getAddress(),
                company.getVatNumber(), FileStorageService.imageName(company.getLogoPath()),
                company.getCity() == null ? null : mapToCodeListValueDTO(company.getCity()),
                company.getSize() == null ? null : mapToCodeListValueDTO(company.getSize()),
                company.getSectors().stream().map(this::mapToCodeListValueDTO).toList(),
                company.getOffices().stream().map(this::mapToCodeListValueDTO).toList(),
                company.getTechnologies().stream().map(this::mapToCodeListValueDTO).toList(),
                editable, manageRecruiters,
                openJobs.stream().map(job -> new CompanyJobDTO(job.getUuid().toString(), job.getTitle(),
                        job.getCity() == null ? null : job.getCity().getDescription(),
                        job.getCity() == null ? null : job.getCity().getDescriptionEl(),
                        job.getWorkMode().name(), job.getEmploymentType().name())).toList());
    }

    public CategoryReadOnlyDTO mapToCategoryReadOnlyDTO(CodeListValue category) {
        return new CategoryReadOnlyDTO(category.getId(), category.getUcode(), category.getDescription(),
                category.getDescriptionEl(), category.getIcon());
    }

    public JobPostingReadOnlyDTO mapToJobPostingReadOnlyDTO(JobPosting posting, LocalDate today) {
        return mapToJobPostingReadOnlyDTO(posting, today, null);
    }

    public JobPostingReadOnlyDTO mapToJobPostingReadOnlyDTO(JobPosting posting, LocalDate today, Company viewerCompany) {
        return new JobPostingReadOnlyDTO(
                posting.getUuid().toString(),
                posting.getTitle(),
                posting.getDescription(),
                posting.getCompany().getId(),
                posting.getCompany().getName(),
                FileStorageService.imageName(posting.getCompany().getLogoPath()),
                posting.getCategory().getId(),
                posting.getCategory().getDescription(),
                posting.getCategory().getDescriptionEl(),
                posting.getCity() == null ? null : posting.getCity().getId(),
                posting.getCity() == null ? null : posting.getCity().getDescription(),
                posting.getCity() == null ? null : posting.getCity().getDescriptionEl(),
                posting.getWorkMode().name(),
                posting.getEmploymentType().name(),
                posting.getExperienceLevel() == null ? null : posting.getExperienceLevel().name(),
                posting.getSalaryMin(),
                posting.getSalaryMax(),
                posting.getOpenings(),
                posting.getApplicationDeadline(),
                posting.getStatus().name(),
                posting.isAcceptingApplications(today),
                viewerCompany != null && posting.belongsTo(viewerCompany),
                mapToUserSummaryDTO(posting.getAuthor()),
                posting.getCreatedAt(),
                posting.getTechnologies().stream().map(this::mapToTechnologySkillDTO).toList(),
                null);
    }

    public ApplicationRefDTO mapToApplicationRefDTO(Application application) {
        return new ApplicationRefDTO(application.getUuid().toString(), application.getStatus().name());
    }

    public ApplicationSummaryDTO mapToApplicationSummaryDTO(Application application) {
        return new ApplicationSummaryDTO(
                application.getUuid().toString(),
                application.getPosting().getUuid().toString(),
                application.getPosting().getTitle(),
                application.getCompany().getName(),
                mapToUserSummaryDTO(application.getCandidate()),
                application.getStatus().name(),
                application.getCreatedAt(),
                application.getUpdatedAt());
    }

    public ApplicationReadOnlyDTO mapToApplicationReadOnlyDTO(Application application,
                                                              ApplicationAction.Side viewerSide) {
        JobPosting posting = application.getPosting();
        StoredFile cv = application.getCv();
        return new ApplicationReadOnlyDTO(
                application.getUuid().toString(),
                posting.getUuid().toString(),
                posting.getTitle(),
                posting.getStatus().name(),
                application.getCompany().getId(),
                application.getCompany().getName(),
                mapToUserSummaryDTO(application.getCandidate()),
                application.getCandidate().getEmail(),
                application.getCandidate().getGithubUsername(),
                application.getCandidate().getCity() == null ? null
                        : mapToCodeListValueDTO(application.getCandidate().getCity()),
                application.getCandidate().getTechnologies().stream().map(this::mapToTechnologySkillDTO).toList(),
                posting.getTechnologies().stream().map(this::mapToTechnologySkillDTO).toList(),
                application.getStatus().name(),
                application.getCoverLetter(),
                cv == null ? null : cv.fileName(),
                cv == null ? null : cv.sizeBytes(),
                application.getStatusChanges().stream().map(this::mapToStatusChangeDTO).toList(),
                application.getInterviews().stream().map(this::mapToInterviewReadOnlyDTO).toList(),
                ApplicationAction.availableFor(application.getStatus(), viewerSide).stream().map(Enum::name).toList(),
                application.getCreatedAt());
    }

    public StatusChangeDTO mapToStatusChangeDTO(ApplicationStatusChange change) {
        return new StatusChangeDTO(
                change.getFromStatus() == null ? null : change.getFromStatus().name(),
                change.getToStatus().name(),
                mapToUserSummaryDTO(change.getChangedBy()),
                change.getChangedAt(),
                change.getComment());
    }

    private static String ucodeOf(CodeListValue value) {
        return value == null ? null : value.getUcode();
    }

    public InterviewReadOnlyDTO mapToInterviewReadOnlyDTO(Interview interview) {
        return new InterviewReadOnlyDTO(
                interview.getRoundNumber(),
                interview.getScheduledAt(),
                interview.getLocation(),
                interview.getNotes(),
                mapToUserSummaryDTO(interview.getScheduledBy()));
    }

    // Οι κλίμακες με τη σειρά που τις διαβάζει ο άνθρωπος: γενική πρώτα, μετά οι νέοι, ανά παιδιά και όριο.
    public SalaryRateYearDTO mapToSalaryRateYearDTO(SalaryRateYear year) {
        return new SalaryRateYearDTO(
                year.getTaxYear(),
                year.getEmployeePct(),
                year.getEmployerPct(),
                year.getContributionCeiling(),
                year.getSourceUrl(),
                year.getCheckedOn(),
                year.isActive(),
                year.getBrackets().stream()
                        .sorted(Comparator.comparing(SalaryTaxBracket::getMaxAge,
                                        Comparator.nullsFirst(Comparator.naturalOrder()))
                                .thenComparingInt(SalaryTaxBracket::getChildren)
                                .thenComparing(SalaryTaxBracket::getUpTo,
                                        Comparator.nullsLast(Comparator.naturalOrder())))
                        .map(b -> new SalaryTaxBracketDTO(b.getMaxAge(), b.getChildren(), b.getUpTo(), b.getRatePct()))
                        .toList(),
                year.getReductions().stream()
                        .sorted(Comparator.comparingInt(SalaryTaxReduction::getChildren))
                        .map(r -> new SalaryTaxReductionDTO(r.getChildren(), r.getAmount(), r.getPhaseOutFrom(),
                                r.getPhaseOutPer1000()))
                        .toList());
    }

    public SalaryCalculationDTO mapToSalaryCalculationDTO(SalaryRateYear year, SalaryCalculation result) {
        return new SalaryCalculationDTO(
                year.getTaxYear(),
                year.getSourceUrl(),
                year.getCheckedOn(),
                year.getEmployeePct(),
                year.getEmployerPct(),
                result.payments(),
                result.grossAnnual(),
                result.grossPerPayment(),
                result.employeeContributions(),
                result.taxableIncome(),
                result.brackets().stream()
                        .map(b -> new SalaryCalculationDTO.Bracket(b.from(), b.upTo(), b.ratePct(), b.taxed(), b.tax()))
                        .toList(),
                result.taxBeforeReduction(),
                result.taxReduction(),
                result.incomeTax(),
                result.netAnnual(),
                result.netPerPayment(),
                result.employerContributions(),
                result.employerCost());
    }
}
