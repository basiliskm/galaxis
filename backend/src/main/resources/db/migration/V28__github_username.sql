-- V28__github_username.sql
-- Ο λογαριασμός GitHub του υποψηφίου (αίτημα χρήστη 14/12): προαιρετικό πεδίο στην εγγραφή και στον
-- λογαριασμό, και σύνδεσμος για την εταιρεία μέσα σε κάθε αίτησή του.
--
-- Κρατάμε μόνο το username· ο σύνδεσμος είναι πάντα https://github.com/<username>. Έτσι δεν μπαίνει
-- στη βάση κανένα άλλο URL. Οι κανόνες του GitHub: 1 έως 39 γράμματα λατινικά, ψηφία και μονές
-- παύλες, όχι παύλα στην αρχή ή στο τέλος.

ALTER TABLE user_details
    ADD COLUMN github_username VARCHAR(39) NULL
        COMMENT 'GitHub username of the candidate; the link is https://github.com/<username>; empty = not given'
        AFTER cv_storage_path,
    ADD CONSTRAINT ck_user_details_github CHECK (
        github_username IS NULL OR REGEXP_LIKE(github_username, '^[A-Za-z0-9](-?[A-Za-z0-9])*$', 'c'));
