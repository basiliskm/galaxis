package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.authentication.ClientInfo;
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
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.VerificationStartedDTO;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

public interface IUserService {
    VerificationStartedDTO startCandidateSignup(CandidateSignupDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException;

    UserReadOnlyDTO registerCandidate(CandidateRegisterDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException;

    /** Η εγγραφή με προαιρετικό βιογραφικό (PDF ως 5 MB), που μπαίνει στον λογαριασμό. */
    UserReadOnlyDTO registerCandidate(CandidateRegisterDTO dto, MultipartFile cv, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException;

    VerificationStartedDTO startEmployerSignup(EmployerSignupDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException;

    UserReadOnlyDTO registerEmployer(EmployerRegisterDTO dto, ClientInfo client)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException, VerificationException;

    UserReadOnlyDTO createRecruiter(RecruiterInsertDTO dto)
            throws EntityAlreadyExistsException, EntityInvalidArgumentException;

    PageDTO<UserReadOnlyDTO> getUsers(Role role, String text, Pageable pageable);

    UserReadOnlyDTO setAdmin(UUID uuid, boolean admin, User actor)
            throws EntityNotFoundException, EntityInvalidArgumentException;

    List<CompanyRecruiterDTO> getCompanyRecruiters(Long companyId, User viewer)
            throws EntityNotFoundException, EntityNotAuthorizedException;

    CompanyRecruiterDTO createCompanyRecruiter(Long companyId, CompanyRecruiterInsertDTO dto, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityAlreadyExistsException;

    CompanyRecruiterDTO setHr(Long companyId, UUID recruiterUuid, boolean hr, User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidArgumentException;

    UserReadOnlyDTO setActive(UUID uuid, boolean active, User actor)
            throws EntityNotFoundException, EntityInvalidArgumentException;

    void deleteUser(UUID uuid, User actor) throws EntityNotFoundException, EntityInvalidStateException;
}
