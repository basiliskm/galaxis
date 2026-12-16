package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.AccountPreferencesDTO;
import gr.aueb.cf.galaxis.dto.AccountUpdateDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.web.multipart.MultipartFile;

public interface IAccountService {

    UserReadOnlyDTO changeAvatar(User viewer, MultipartFile file)
            throws EntityNotFoundException, EntityInvalidArgumentException;

    UserReadOnlyDTO removeAvatar(User viewer) throws EntityNotFoundException;

    UserReadOnlyDTO changeCv(User viewer, MultipartFile file)
            throws EntityNotFoundException, EntityInvalidArgumentException, EntityInvalidStateException;

    UserReadOnlyDTO removeCv(User viewer) throws EntityNotFoundException, EntityInvalidStateException;

    CvDownload getCv(User viewer) throws EntityNotFoundException;

    UserReadOnlyDTO update(User viewer, AccountUpdateDTO dto) throws EntityNotFoundException, EntityInvalidArgumentException;

    UserReadOnlyDTO changePreferences(User viewer, AccountPreferencesDTO dto) throws EntityNotFoundException;
}
