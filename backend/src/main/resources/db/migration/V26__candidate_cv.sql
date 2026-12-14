-- V26__candidate_cv.sql
-- Το βιογραφικό του λογαριασμού (αίτημα χρήστη 14/12): ο υποψήφιος ανεβάζει ένα PDF στον λογαριασμό
-- του, προαιρετικά και στην εγγραφή, και η φόρμα της αίτησης το προτείνει.
--
-- Η αίτηση κρατά πάντα ΔΙΚΟ της αντίγραφο (applications.cv_*): ο υποψήφιος μπορεί αργότερα να
-- αλλάξει ή να σβήσει το βιογραφικό του λογαριασμού, ενώ η εταιρεία πρέπει να βλέπει αυτό που της
-- στάλθηκε. Γι' αυτό εδώ δεν υπάρχει σύνδεση με τις αιτήσεις.
--
-- Οι τρεις στήλες είναι ή όλες κενές (χωρίς βιογραφικό) ή όλες γεμάτες.

ALTER TABLE user_details
    ADD COLUMN cv_file_name    VARCHAR(255) NULL COMMENT 'Original file name of the account CV, used when it is downloaded; empty = no CV' AFTER avatar_path,
    ADD COLUMN cv_size_bytes   BIGINT       NULL COMMENT 'Size of the account CV in bytes, at most 5 MB' AFTER cv_file_name,
    ADD COLUMN cv_storage_path VARCHAR(500) NULL COMMENT 'Where the account CV file lives on disk, relative to the upload folder; each application keeps its own copy' AFTER cv_size_bytes,
    ADD CONSTRAINT ck_user_details_cv CHECK (
        (cv_file_name IS NULL AND cv_size_bytes IS NULL AND cv_storage_path IS NULL)
        OR (cv_file_name IS NOT NULL AND cv_size_bytes > 0 AND cv_storage_path IS NOT NULL));
