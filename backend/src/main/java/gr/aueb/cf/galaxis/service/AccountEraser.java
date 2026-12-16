package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.ApplicationRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

// Η γραμμή του users μένει, γιατί σε αυτήν δείχνουν τα created_by / updated_by όλων των πινάκων.
// Όλα τα άλλα στοιχεία του λογαριασμού σβήνονται, και τα αρχεία του φεύγουν μετά το commit.
@Component
@RequiredArgsConstructor
public class AccountEraser {
    private static final List<String> OWN_ROWS = List.of(
            "notifications", "user_log", "user_identities", "user_technologies", "user_job_categories", "user_roles",
            "recruiter_profiles", "user_credentials", "user_details");

    private final EntityManager entityManager;
    private final ApplicationRepository applicationRepository;
    private final UploadedFiles uploadedFiles;

    public void erase(User user, User actor) {
        applicationRepository.findAllByCandidateAndStatusIn(user, ApplicationStatus.ACTIVE)
                .forEach(Application::closeBecauseCandidateDeleted);
        entityManager.flush();

        List<String> files = new ArrayList<>();
        if (user.getAvatarPath() != null) {
            files.add(user.getAvatarPath());
        }
        StoredFile cv = user.getCv();
        if (cv != null) {
            files.add(cv.storagePath());
        }
        for (Object path : entityManager.createNativeQuery(
                        "SELECT cv_storage_path FROM applications WHERE candidate_id = :id AND cv_storage_path IS NOT NULL")
                .setParameter("id", user.getId())
                .getResultList()) {
            files.add((String) path);
        }

        // οι συνομιλίες του σβήνονται ολόκληρες, και για τον άλλον (V32)
        for (Object path : entityManager.createNativeQuery("""
                        SELECT m.file_storage_path FROM messages m JOIN conversations c ON c.id = m.conversation_id
                        WHERE (c.recruiter_id = :id OR c.candidate_id = :id) AND m.file_storage_path IS NOT NULL""")
                .setParameter("id", user.getId())
                .getResultList()) {
            files.add((String) path);
        }
        for (String table : List.of("messages", "conversation_participants")) {
            entityManager.createNativeQuery("DELETE FROM " + table + " WHERE conversation_id IN "
                            + "(SELECT id FROM conversations WHERE recruiter_id = :id OR candidate_id = :id)")
                    .setParameter("id", user.getId())
                    .executeUpdate();
        }
        entityManager.createNativeQuery("DELETE FROM conversations WHERE recruiter_id = :id OR candidate_id = :id")
                .setParameter("id", user.getId())
                .executeUpdate();

        update("UPDATE applications SET cover_letter = NULL, cv_file_name = NULL, cv_content_type = NULL, "
                + "cv_size_bytes = NULL, cv_storage_path = NULL, updated = UTC_TIMESTAMP(6), updated_by = :actor "
                + "WHERE candidate_id = :id", user, actor);
        entityManager.createNativeQuery("DELETE FROM verification_codes WHERE user_id = :id OR email = :email")
                .setParameter("id", user.getId())
                .setParameter("email", user.getEmail())
                .executeUpdate();
        for (String table : OWN_ROWS) {
            entityManager.createNativeQuery("DELETE FROM " + table + " WHERE user_id = :id")
                    .setParameter("id", user.getId())
                    .executeUpdate();
        }
        update("UPDATE users SET firstname = '', lastname = '', updated = UTC_TIMESTAMP(6), updated_by = :actor "
                + "WHERE id = :id", user, actor);

        // τίποτα από τον παλιό λογαριασμό δεν μένει στη μνήμη για να ξαναγραφτεί στο commit
        entityManager.clear();
        files.forEach(uploadedFiles::remove);
    }

    private void update(String sql, User user, User actor) {
        entityManager.createNativeQuery(sql)
                .setParameter("id", user.getId())
                .setParameter("actor", actor.getId())
                .executeUpdate();
    }
}
