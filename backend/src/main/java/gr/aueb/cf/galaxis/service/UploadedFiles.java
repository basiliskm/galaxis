package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.model.StoredFile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

// Εικόνες και βιογραφικά του λογαριασμού: το παλιό αρχείο σβήνεται μόνο αν περάσει το commit·
// το νέο, μόνο αν δεν περάσει.
@Component
@RequiredArgsConstructor
public class UploadedFiles {
    private final IFileStorageService fileStorageService;

    public String replaceImage(String oldPath, MultipartFile file, String field) throws EntityInvalidArgumentException {
        String newPath = fileStorageService.storeImage(file, field);
        afterCompletion(oldPath, newPath);
        return newPath;
    }

    public StoredFile replaceCv(StoredFile old, MultipartFile file) throws EntityInvalidArgumentException {
        StoredFile cv = fileStorageService.storeCv(file);
        afterCompletion(old == null ? null : old.storagePath(), cv.storagePath());
        return cv;
    }

    // Ένα νέο αρχείο που μένει μόνο αν περάσει το commit.
    public void removeUnlessCommitted(String newPath) {
        afterCompletion(null, newPath);
    }

    public void remove(String oldPath) {
        afterCompletion(oldPath, null);
    }

    private void afterCompletion(String deleteOnCommit, String deleteOnRollback) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                String path = status == STATUS_COMMITTED ? deleteOnCommit : deleteOnRollback;
                if (path != null) {
                    fileStorageService.delete(path);
                }
            }
        });
    }
}
