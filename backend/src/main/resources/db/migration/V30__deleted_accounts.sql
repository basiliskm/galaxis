-- V30__deleted_accounts.sql
-- Ο admin διαγράφει έναν απενεργοποιημένο λογαριασμό. Η γραμμή του users μένει, χωρίς όνομα, γιατί σε αυτήν
-- δείχνουν τα created_by / updated_by όλων των πινάκων (οι triggers δεν τα αλλάζουν). Όλα τα άλλα στοιχεία του
-- σβήνονται· οι αιτήσεις του μένουν στην εταιρεία, ανώνυμες, χωρίς συνοδευτικό μήνυμα και βιογραφικό.

ALTER TABLE users
    MODIFY COLUMN firstname VARCHAR(100) NOT NULL COMMENT 'First name as the user typed it; empty once the account is deleted',
    MODIFY COLUMN lastname  VARCHAR(100) NOT NULL COMMENT 'Last name as the user typed it; empty once the account is deleted';

ALTER TABLE applications
    MODIFY COLUMN cv_file_name    VARCHAR(255) NULL COMMENT 'Original file name of the CV, used when it is downloaded; NULL once the candidate account is deleted',
    MODIFY COLUMN cv_size_bytes   BIGINT       NULL COMMENT 'Size of the CV in bytes, at most 5 MB; NULL once the candidate account is deleted',
    MODIFY COLUMN cv_storage_path VARCHAR(500) NULL COMMENT 'Where the CV file lives on disk, relative to the upload folder; NULL once the candidate account is deleted',
    -- το βιογραφικό υπάρχει ολόκληρο ή καθόλου
    ADD CONSTRAINT ck_applications_cv CHECK (
        (cv_file_name IS NOT NULL AND cv_size_bytes IS NOT NULL AND cv_storage_path IS NOT NULL)
        OR (cv_file_name IS NULL AND cv_size_bytes IS NULL AND cv_storage_path IS NULL AND cv_content_type IS NULL));
