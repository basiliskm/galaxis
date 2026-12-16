-- Η γλώσσα των email ως τιμή λίστας, και ένα σχόλιο στη μορφή του κανόνα (απόφαση χρήστη 16/12, docs/02 §30).
--
-- Το V34 έβαλε τη γλώσσα ως CHAR(2) με CHECK (language IN ('el', 'en')): λίστα κειμένου, που ο κανόνας της βάσης
-- (db/checks/schema_check.sql, CHECK_WITH_TEXT_LIST) δεν επιτρέπει. Γίνεται όπως κάθε άλλη λίστα: τιμή του
-- code_list_values (λίστα LANGUAGE), FK και έλεγχος λίστας στους triggers. Το API δεν αλλάζει ("el" / "en").
-- Το σχόλιο του notifications.status_id (V33) δεν είχε τη μορφή «FK -> CODE_LIST_VALUES. List: …».

-- ---------------------------------------------------------------- λίστα
INSERT INTO code_list (code, description) VALUES
    ('LANGUAGE', 'Languages of the screens and the emails');

INSERT INTO code_list_values (cl_code, ucode, description, description_el, display_order) VALUES
    ('LANGUAGE', 'LANG_EL', 'Greek',   'Ελληνικά', 10),
    ('LANGUAGE', 'LANG_EN', 'English', 'Αγγλικά',  20);

-- ---------------------------------------------------------------- user_details.language -> language_id
ALTER TABLE user_details
    ADD COLUMN language_id BIGINT NULL
        COMMENT 'FK -> CODE_LIST_VALUES. List: LANGUAGE (Languages of the screens and the emails). Values: LANG_EL, LANG_EN; the language of the emails, the last one the user chose in the app; empty = English'
        AFTER github_username,
    ADD CONSTRAINT fk_user_details_language FOREIGN KEY (language_id) REFERENCES code_list_values (id);

UPDATE user_details d
JOIN code_list_values v ON v.cl_code = 'LANGUAGE' AND v.ucode = CONCAT('LANG_', UPPER(d.language))
SET d.language_id = v.id
WHERE d.language IS NOT NULL;

ALTER TABLE user_details
    DROP CHECK ck_user_details_language,
    DROP COLUMN language;

-- ---------------------------------------------------------------- triggers: + έλεγχος λίστας για τη γλώσσα
DROP TRIGGER bi_user_details;
DROP TRIGGER bu_user_details;

DELIMITER //

CREATE TRIGGER bi_user_details BEFORE INSERT ON user_details FOR EACH ROW
BEGIN
    SET NEW.created    = COALESCE(NEW.created, UTC_TIMESTAMP(6));
    SET NEW.created_by = COALESCE(NEW.created_by, 0);
    SET NEW.updated    = COALESCE(NEW.updated, NEW.created);
    SET NEW.updated_by = COALESCE(NEW.updated_by, NEW.created_by);
    SET NEW.email      = LOWER(TRIM(NEW.email));
    IF NEW.employment_status_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.employment_status_id AND cl_code = 'EMPLOYMENT_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.employment_status_id: not a value of list EMPLOYMENT_STATUS';
    END IF;
    IF NEW.city_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.city_id AND cl_code = 'CITY') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.city_id: not a value of list CITY';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.active_id AND cl_code = 'ACTIVE_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.active_id: not a value of list ACTIVE_STATUS';
    END IF;
    IF NEW.language_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.language_id AND cl_code = 'LANGUAGE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.language_id: not a value of list LANGUAGE';
    END IF;
END//

CREATE TRIGGER bu_user_details BEFORE UPDATE ON user_details FOR EACH ROW
BEGIN
    SET NEW.created = OLD.created;
    SET NEW.created_by = OLD.created_by;
    IF NEW.updated <=> OLD.updated THEN
        SET NEW.updated = UTC_TIMESTAMP(6);
        IF NEW.updated_by <=> OLD.updated_by THEN SET NEW.updated_by = 0; END IF;
    END IF;
    SET NEW.updated_by = COALESCE(NEW.updated_by, 0);
    SET NEW.email      = LOWER(TRIM(NEW.email));
    IF NEW.employment_status_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.employment_status_id AND cl_code = 'EMPLOYMENT_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.employment_status_id: not a value of list EMPLOYMENT_STATUS';
    END IF;
    IF NEW.city_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.city_id AND cl_code = 'CITY') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.city_id: not a value of list CITY';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.active_id AND cl_code = 'ACTIVE_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.active_id: not a value of list ACTIVE_STATUS';
    END IF;
    IF NEW.language_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.language_id AND cl_code = 'LANGUAGE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_details.language_id: not a value of list LANGUAGE';
    END IF;
END//

DELIMITER ;

-- ---------------------------------------------------------------- σχόλιο στη μορφή του κανόνα
ALTER TABLE notifications
    MODIFY COLUMN status_id BIGINT NULL
        COMMENT 'FK -> CODE_LIST_VALUES. List: APPLICATION_STATUS (Hiring pipeline status of an application). Values: APPL_SUBMITTED, APPL_SCREENING, APPL_INTERVIEW, APPL_OFFERED, APPL_HIRED, APPL_DECLINED, APPL_REJECTED, APPL_WITHDRAWN; the status the application reached at that moment; empty = no application';
