-- V33__notifications.sql
-- Κέντρο ειδοποιήσεων στην αρχική και καμπανάκι στη μπάρα (αίτημα χρήστη 16/12, docs/02 §29).
--
-- Αποφάσεις χρήστη:
--   * νέος πίνακας, μία γραμμή ανά ειδοποίηση και παραλήπτη, με «διαβάστηκε» ανά γραμμή·
--   * γεγονότα: νέα αίτηση σε αγγελία της εταιρείας, αλλαγή κατάστασης αίτησης (προς τον υποψήφιο),
--     απάντηση του υποψηφίου (αποδοχή, άρνηση, απόσυρση) και αγγελία που καλύφθηκε·
--   * από την πλευρά της εταιρείας ειδοποιούνται όλοι οι ενεργοί recruiters της.
--
-- Το κείμενο ΔΕΝ αποθηκεύεται: το φτιάχνει η οθόνη από τον τύπο και την κατάσταση, στη γλώσσα του χρήστη.

-- ---------------------------------------------------------------- λίστα
INSERT INTO code_list (code, description) VALUES
    ('NOTIFICATION_TYPE', 'What a notification of the notification centre is about');

INSERT INTO code_list_values (cl_code, ucode, description, display_order) VALUES
    ('NOTIFICATION_TYPE', 'NT_NEW_APPLICATION',     'New application to a job posting of the company', 10),
    ('NOTIFICATION_TYPE', 'NT_APPLICATION_STATUS',  'An application moved to another status',          20),
    ('NOTIFICATION_TYPE', 'NT_POSTING_FILLED',      'Every opening of a job posting was filled',        30);

-- ---------------------------------------------------------------- ο πίνακας
CREATE TABLE notifications (
    id             BIGINT      NOT NULL AUTO_INCREMENT COMMENT 'Primary key',
    uuid           BINARY(16)  NOT NULL COMMENT 'Public id of the notification, used in the API',
    user_id        BIGINT      NOT NULL COMMENT 'FK -> USERS. Who receives the notification',
    type_id        BIGINT      NOT NULL COMMENT 'FK -> CODE_LIST_VALUES. List: NOTIFICATION_TYPE (What a notification is about). Values: NT_NEW_APPLICATION, NT_APPLICATION_STATUS, NT_POSTING_FILLED',
    posting_id     BIGINT      NOT NULL COMMENT 'FK -> JOB_POSTINGS. The job posting the notification is about',
    application_id BIGINT      NULL COMMENT 'FK -> APPLICATIONS. The application the notification is about; empty = about the whole job posting',
    status_id      BIGINT      NULL COMMENT 'FK -> CODE_LIST_VALUES. List: APPLICATION_STATUS. The status the application reached at that moment; empty = no application',
    -- η συγκεκριμένη συνέντευξη, ώστε η ειδοποίηση να κρατά τη δική της ημερομηνία κι όταν οριστεί νέος γύρος
    interview_id   BIGINT      NULL COMMENT 'FK -> INTERVIEWS. The interview that was scheduled; empty = not about an interview',
    read_at        DATETIME(6) NULL COMMENT 'When the user read the notification (UTC); empty = unread',
    created        DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was created (UTC)',
    created_by     BIGINT      NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who created the row; 0 = system',
    updated        DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was last changed (UTC)',
    updated_by     BIGINT      NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who last changed the row; 0 = system',
    CONSTRAINT pk_notifications PRIMARY KEY (id),
    CONSTRAINT uk_notifications_uuid UNIQUE (uuid),
    -- κατάσταση και συνέντευξη υπάρχουν μόνο μαζί με αίτηση
    CONSTRAINT ck_notifications_status CHECK (status_id IS NULL OR application_id IS NOT NULL),
    CONSTRAINT ck_notifications_interview CHECK (interview_id IS NULL OR application_id IS NOT NULL),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_notifications_type FOREIGN KEY (type_id) REFERENCES code_list_values (id),
    CONSTRAINT fk_notifications_posting FOREIGN KEY (posting_id) REFERENCES job_postings (id),
    CONSTRAINT fk_notifications_application FOREIGN KEY (application_id) REFERENCES applications (id),
    CONSTRAINT fk_notifications_status FOREIGN KEY (status_id) REFERENCES code_list_values (id),
    CONSTRAINT fk_notifications_interview FOREIGN KEY (interview_id) REFERENCES interviews (id),
    CONSTRAINT fk_notifications_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_notifications_updated_by FOREIGN KEY (updated_by) REFERENCES users (id),
    -- η λίστα του χρήστη, η νεότερη πρώτη, και το πλήθος των αδιάβαστων
    INDEX ix_notifications_user (user_id, created),
    INDEX ix_notifications_unread (user_id, read_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Notifications of the notification centre: new applications, status changes, answers of candidates, filled job postings';

-- ---------------------------------------------------------------- triggers (όπως στο V7)
DELIMITER //

CREATE TRIGGER bi_notifications BEFORE INSERT ON notifications FOR EACH ROW
BEGIN
    SET NEW.created    = COALESCE(NEW.created, UTC_TIMESTAMP(6));
    SET NEW.created_by = COALESCE(NEW.created_by, 0);
    SET NEW.updated    = COALESCE(NEW.updated, NEW.created);
    SET NEW.updated_by = COALESCE(NEW.updated_by, NEW.created_by);
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.type_id AND cl_code = 'NOTIFICATION_TYPE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'notifications.type_id: not a value of list NOTIFICATION_TYPE';
    END IF;
    IF NEW.status_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.status_id AND cl_code = 'APPLICATION_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'notifications.status_id: not a value of list APPLICATION_STATUS';
    END IF;
END//

CREATE TRIGGER bu_notifications BEFORE UPDATE ON notifications FOR EACH ROW
BEGIN
    SET NEW.created = OLD.created;
    SET NEW.created_by = OLD.created_by;
    IF NEW.updated <=> OLD.updated THEN
        SET NEW.updated = UTC_TIMESTAMP(6);
        IF NEW.updated_by <=> OLD.updated_by THEN SET NEW.updated_by = 0; END IF;
    END IF;
    SET NEW.updated_by = COALESCE(NEW.updated_by, 0);
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.type_id AND cl_code = 'NOTIFICATION_TYPE') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'notifications.type_id: not a value of list NOTIFICATION_TYPE';
    END IF;
    IF NEW.status_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.status_id AND cl_code = 'APPLICATION_STATUS') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'notifications.status_id: not a value of list APPLICATION_STATUS';
    END IF;
END//

DELIMITER ;
