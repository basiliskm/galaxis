-- V25__job_city_and_experience_level.sql
-- Η σελίδα των αγγελιών στο ύφος του kariera.gr (αίτημα χρήστη 14/12):
--
--   * Η πόλη της αγγελίας γίνεται τιμή της λίστας CITY (city_id) αντί για ελεύθερο κείμενο
--     (location). Με κείμενο η αναζήτηση «Αθήνα» δεν έβρισκε ποτέ την αγγελία «Athens».
--   * Νέα λίστα EXPERIENCE_LEVEL (Junior, Mid, Senior, Lead), δεμένη με enum της Java όπως ο
--     τρόπος εργασίας: φίλτρο της σελίδας και πεδίο της φόρμας της αγγελίας.
--   * Έξι ακόμη πόλεις στη λίστα CITY, με τη θέση τους στον χάρτη της αρχικής.
--
-- Οι υπάρχουσες αγγελίες δεν παίρνουν επίπεδο εμπειρίας: δεν το ξέρουμε, και η στήλη μένει κενή.
-- Η εφαρμογή το ζητά σε κάθε νέα αγγελία και σε κάθε αλλαγή.

-- ---------------------------------------------------------------- νέες πόλεις
-- Θέση στον χάρτη με την προβολή του V15: x = 43 + (μήκος - 19.6) × 36, y = 12 + (41.75 - πλάτος) × 46
INSERT INTO code_list_values (cl_code, ucode, description, description_el, map_x, map_y, display_order) VALUES
    ('CITY', 'CITY_VOLOS',    'Volos',    'Βόλος',    163, 122, 70),
    ('CITY', 'CITY_KAVALA',   'Kavala',   'Καβάλα',   216, 49,  80),
    ('CITY', 'CITY_CHANIA',   'Chania',   'Χανιά',    202, 299, 90),
    ('CITY', 'CITY_KALAMATA', 'Kalamata', 'Καλαμάτα', 133, 229, 100),
    ('CITY', 'CITY_RHODES',   'Rhodes',   'Ρόδος',    353, 257, 110),
    ('CITY', 'CITY_CORFU',    'Corfu',    'Κέρκυρα',  55,  110, 120);

UPDATE code_list
SET description = 'Cities: head offices and offices of the companies, homes of the candidates, places of the job postings'
WHERE code = 'CITY';

-- ---------------------------------------------------------------- η λίστα EXPERIENCE_LEVEL
INSERT INTO code_list (code, description, editable) VALUES
    ('EXPERIENCE_LEVEL', 'Experience a job posting asks for', 0);

INSERT INTO code_list_values (cl_code, ucode, description, description_el, display_order) VALUES
    ('EXPERIENCE_LEVEL', 'EXP_JUNIOR', 'Junior', 'Junior', 10),
    ('EXPERIENCE_LEVEL', 'EXP_MID',    'Mid',    'Mid',    20),
    ('EXPERIENCE_LEVEL', 'EXP_SENIOR', 'Senior', 'Senior', 30),
    ('EXPERIENCE_LEVEL', 'EXP_LEAD',   'Lead',   'Lead',   40);

-- ---------------------------------------------------------------- job_postings
ALTER TABLE job_postings
    ADD COLUMN city_id BIGINT NULL COMMENT 'FK -> CODE_LIST_VALUES. List: CITY (Place of the job; empty only for remote jobs). Values: CITY_ATHENS, CITY_THESSALONIKI, ... (the admin adds more)' AFTER author_id,
    ADD COLUMN experience_level_id BIGINT NULL COMMENT 'FK -> CODE_LIST_VALUES. List: EXPERIENCE_LEVEL (Experience a job posting asks for). Values: EXP_JUNIOR, EXP_MID, EXP_SENIOR, EXP_LEAD; empty in postings older than V25' AFTER employment_type_id,
    ADD CONSTRAINT fk_job_postings_city FOREIGN KEY (city_id) REFERENCES code_list_values (id),
    ADD CONSTRAINT fk_job_postings_experience_level FOREIGN KEY (experience_level_id) REFERENCES code_list_values (id);

-- Ό,τι γράφει ήδη μια αγγελία (ίδιο όνομα, ελληνικό ή αγγλικό) περνά στη λίστα πριν σβηστεί η στήλη.
UPDATE job_postings j
JOIN code_list_values v ON v.cl_code = 'CITY'
    AND (LOWER(v.description) = LOWER(TRIM(j.location)) OR LOWER(v.description_el) = LOWER(TRIM(j.location)))
SET j.city_id = v.id
WHERE j.location IS NOT NULL;

ALTER TABLE job_postings DROP COLUMN location;

-- ---------------------------------------------------------------- triggers του job_postings (όπως στο V7, + οι δύο λίστες)
DROP TRIGGER bi_job_postings;
DROP TRIGGER bu_job_postings;

DELIMITER //

CREATE TRIGGER bi_job_postings BEFORE INSERT ON job_postings FOR EACH ROW
BEGIN
    SET NEW.created    = COALESCE(NEW.created, UTC_TIMESTAMP(6));
    SET NEW.created_by = COALESCE(NEW.created_by, 0);
    SET NEW.updated    = COALESCE(NEW.updated, NEW.created);
    SET NEW.updated_by = COALESCE(NEW.updated_by, NEW.created_by);
    IF NEW.uuid IS NULL THEN SET NEW.uuid = UUID_TO_BIN(UUID()); END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.category_id AND cl_code = 'JOB_CATEGORY') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.category_id: not a value of list JOB_CATEGORY';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.work_mode_id AND cl_code = 'WORK_MODE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.work_mode_id: not a value of list WORK_MODE';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.employment_type_id AND cl_code = 'EMPLOYMENT_TYPE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.employment_type_id: not a value of list EMPLOYMENT_TYPE';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.status_id AND cl_code = 'JOB_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.status_id: not a value of list JOB_STATUS';
    END IF;
    IF NEW.city_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.city_id AND cl_code = 'CITY') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.city_id: not a value of list CITY';
    END IF;
    IF NEW.experience_level_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.experience_level_id AND cl_code = 'EXPERIENCE_LEVEL') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.experience_level_id: not a value of list EXPERIENCE_LEVEL';
    END IF;
END//

CREATE TRIGGER bu_job_postings BEFORE UPDATE ON job_postings FOR EACH ROW
BEGIN
    SET NEW.created = OLD.created;
    SET NEW.created_by = OLD.created_by;
    SET NEW.uuid = OLD.uuid;
    IF NEW.updated <=> OLD.updated THEN
        SET NEW.updated = UTC_TIMESTAMP(6);
        IF NEW.updated_by <=> OLD.updated_by THEN SET NEW.updated_by = 0; END IF;
    END IF;
    SET NEW.updated_by = COALESCE(NEW.updated_by, 0);
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.category_id AND cl_code = 'JOB_CATEGORY') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.category_id: not a value of list JOB_CATEGORY';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.work_mode_id AND cl_code = 'WORK_MODE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.work_mode_id: not a value of list WORK_MODE';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.employment_type_id AND cl_code = 'EMPLOYMENT_TYPE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.employment_type_id: not a value of list EMPLOYMENT_TYPE';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.status_id AND cl_code = 'JOB_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.status_id: not a value of list JOB_STATUS';
    END IF;
    IF NEW.city_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.city_id AND cl_code = 'CITY') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.city_id: not a value of list CITY';
    END IF;
    IF NEW.experience_level_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.experience_level_id AND cl_code = 'EXPERIENCE_LEVEL') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'job_postings.experience_level_id: not a value of list EXPERIENCE_LEVEL';
    END IF;
END//

DELIMITER ;
