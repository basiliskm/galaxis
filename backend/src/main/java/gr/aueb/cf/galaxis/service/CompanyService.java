package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.CompanyProfileDTO;
import gr.aueb.cf.galaxis.dto.CompanyUpdateDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.CodeLists;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.JobPostingStatus;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.CodeListValueRepository;
import gr.aueb.cf.galaxis.repository.CompanyRepository;
import gr.aueb.cf.galaxis.repository.JobPostingRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.specification.JobSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Slf4j
public class CompanyService implements ICompanyService {
    private static final int MAX_JOBS_SHOWN = 50;

    private final CompanyRepository companyRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final JobPostingRepository postingRepository;
    private final CodeListValueRepository codeListValueRepository;
    private final UploadedFiles uploadedFiles;
    private final Mapper mapper;

    @Override
    @Transactional(readOnly = true)
    public CompanyProfileDTO getProfile(Long id, User viewer) throws EntityNotFoundException {
        Company company = companyRepository.findById(id).orElseThrow(() -> notFound(id));
        return profile(company, canEdit(company, viewer), viewer);
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityNotAuthorizedException.class,
            EntityInvalidArgumentException.class })
    public CompanyProfileDTO changeLogo(Long id, MultipartFile file, User viewer)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidArgumentException {
        Company company = editable(id, viewer);
        company.changeLogo(uploadedFiles.replaceImage(company.getLogoPath(), file, "Logo"));
        companyRepository.saveAndFlush(company);
        log.info("Company {} logo changed by {}", id, viewer.getUuid());
        return profile(company, true, viewer);
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityNotAuthorizedException.class })
    public CompanyProfileDTO removeLogo(Long id, User viewer) throws EntityNotFoundException, EntityNotAuthorizedException {
        Company company = editable(id, viewer);
        uploadedFiles.remove(company.getLogoPath());
        company.changeLogo(null);
        companyRepository.saveAndFlush(company);
        return profile(company, true, viewer);
    }

    @Override
    @Transactional(rollbackFor = { EntityNotFoundException.class, EntityNotAuthorizedException.class,
            EntityInvalidArgumentException.class, EntityAlreadyExistsException.class })
    public CompanyProfileDTO update(Long id, CompanyUpdateDTO dto, User viewer)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidArgumentException,
            EntityAlreadyExistsException {
        Company company = editable(id, viewer);

        String name = dto.name().strip().replaceAll("\\s+", " ");
        if (companyRepository.findByNameIgnoreCase(name).filter(other -> !other.getId().equals(id)).isPresent()) {
            throw new EntityAlreadyExistsException("Company", "Company " + name + " already exists");
        }
        changeVatNumber(company, dto.vatNumber(), viewer);

        company.changeProfile(new Company.Profile(name, dto.description(), dto.mission(), dto.website(), dto.email(),
                dto.phone(), dto.address(),
                value(dto.cityId(), CodeLists.CITY, "City", nullable(company.getCity())),
                value(dto.sizeId(), CodeLists.COMPANY_SIZE, "Size", nullable(company.getSize())),
                values(dto.sectorIds(), CodeLists.SECTOR, "Sector", company.getSectors()),
                values(dto.officeCityIds(), CodeLists.CITY, "City", company.getOffices())));
        company.changeTechnologies(values(dto.technologyIds(), CodeLists.TECHNOLOGY, "Technology",
                company.getTechnologies()));
        companyRepository.saveAndFlush(company);
        log.info("Company {} updated by {}", id, viewer.getUuid());
        return profile(company, true, viewer);
    }

    // Μόνο ο admin αλλάζει ένα ΑΦΜ που υπάρχει· ένας εργοδότης το συμπληρώνει μόνο αν λείπει.
    private void changeVatNumber(Company company, String vatNumber, User viewer)
            throws EntityInvalidArgumentException, EntityAlreadyExistsException {
        if (vatNumber == null || vatNumber.equals(company.getVatNumber())) {
            return;
        }
        if (company.getVatNumber() != null && !viewer.hasRole(Role.ADMIN)) {
            throw new EntityInvalidArgumentException("VatNumber", "Only an admin changes the tax number");
        }
        if (companyRepository.findByVatNumber(vatNumber).isPresent()) {
            throw new EntityAlreadyExistsException("VatNumber", "Tax number " + vatNumber + " is taken");
        }
        company.changeVatNumber(vatNumber);
    }

    private Company editable(Long id, User viewer) throws EntityNotFoundException, EntityNotAuthorizedException {
        Company company = companyRepository.findById(id).orElseThrow(() -> notFound(id));
        if (!canEdit(company, viewer)) {
            throw new EntityNotAuthorizedException("Company", "User " + viewer.getUuid() + " cannot edit company " + id);
        }
        return company;
    }

    private boolean canEdit(Company company, User viewer) {
        if (viewer == null) {
            return false;
        }
        if (viewer.hasRole(Role.ADMIN)) {
            return true;
        }
        return recruiterProfileRepository.findByUser(viewer)
                .map(profile -> profile.belongsTo(company))
                .orElse(false);
    }

    private boolean canManageRecruiters(Company company, User viewer) {
        if (viewer == null) {
            return false;
        }
        return viewer.hasRole(Role.ADMIN) || recruiterProfileRepository.findByUser(viewer)
                .map(profile -> profile.isHr() && profile.belongsTo(company))
                .orElse(false);
    }

    private CompanyProfileDTO profile(Company company, boolean editable, User viewer) {
        List<JobPosting> jobs = postingRepository.findAll(
                JobSpecification.hasStatus(JobPostingStatus.OPEN).and(JobSpecification.ofCompany(List.of(company.getId()))),
                PageRequest.of(0, MAX_JOBS_SHOWN, Sort.by(Sort.Direction.DESC, "id"))).getContent();
        return mapper.mapToCompanyProfileDTO(company, editable, canManageRecruiters(company, viewer), jobs);
    }

    // Μια τιμή που έγινε ανενεργή μένει, αν την έχει ήδη η εταιρεία· νέα επιλογή μόνο από τις ενεργές.
    private CodeListValue value(Long id, String listCode, String field, List<CodeListValue> current)
            throws EntityInvalidArgumentException {
        if (id == null) {
            return null;
        }
        CodeListValue value = codeListValueRepository.findByIdAndListCode(id, listCode)
                .filter(found -> found.isActive() || current.contains(found))
                .orElse(null);
        if (value == null) {
            throw new EntityInvalidArgumentException(field, field + " " + id + " is not a value of list " + listCode);
        }
        return value;
    }

    private List<CodeListValue> values(Collection<Long> ids, String listCode, String field, List<CodeListValue> current)
            throws EntityInvalidArgumentException {
        List<CodeListValue> values = new ArrayList<>();
        for (Long id : ids.stream().filter(Objects::nonNull).distinct().toList()) {
            values.add(value(id, listCode, field, current));
        }
        return values;
    }

    private static List<CodeListValue> nullable(CodeListValue value) {
        return value == null ? List.of() : List.of(value);
    }

    private static EntityNotFoundException notFound(Long id) {
        return new EntityNotFoundException("Company", "Company " + id + " not found");
    }
}
