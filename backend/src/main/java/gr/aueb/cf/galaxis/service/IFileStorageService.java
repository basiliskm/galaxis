package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.model.StoredFile;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

public interface IFileStorageService {
    StoredFile storeCv(MultipartFile file) throws EntityInvalidArgumentException;

    StoredFile copyCv(StoredFile cv) throws EntityNotFoundException;

    Resource load(String storagePath) throws EntityNotFoundException;

    void delete(String storagePath);

    String storeImage(MultipartFile file, String field) throws EntityInvalidArgumentException;

    String storeImage(byte[] content, String field) throws EntityInvalidArgumentException;

    StoredImage loadImage(String name) throws EntityNotFoundException;

    StoredFile storeAttachment(MultipartFile file) throws EntityInvalidArgumentException;

    Resource loadAttachment(String storagePath) throws EntityNotFoundException;

    record StoredImage(Resource resource, String contentType) {
    }
}
