-- V27__user_identities.sql
-- Σύνδεση με Google και GitHub (αίτημα χρήστη 14/12, docs/02 §23). Μία γραμμή = ένας λογαριασμός
-- Google ή GitHub που μπαίνει σε έναν χρήστη του GalAxis.
--
-- Αποφάσεις χρήστη:
--   * νέος πίνακας, όχι στήλες στο users: ένας χρήστης μπορεί να έχει και Google και GitHub, και ένας
--     τρίτος πάροχος αργότερα είναι μια τιμή λίστας, όχι νέα στήλη·
--   * email ήδη γραμμένο στο GalAxis, που ο πάροχος έχει επιβεβαιώσει → η γραμμή μπαίνει αυτόματα·
--   * νέος χρήστης από πάροχο → καμία αλλαγή στο users: παίρνει άχρηστο κωδικό πρόσβασης, και αν θέλει
--     δικό του τον ορίζει με το «Ξέχασες τον κωδικό;».
--
-- Τα tokens του παρόχου ΔΕΝ αποθηκεύονται πουθενά: τα χρειαζόμαστε μόνο για να διαβάσουμε ποιος είναι.

-- ---------------------------------------------------------------- λίστα
INSERT INTO code_list (code, description) VALUES
    ('IDENTITY_PROVIDER', 'Outside services a user can log in with');

INSERT INTO code_list_values (cl_code, ucode, description, display_order) VALUES
    ('IDENTITY_PROVIDER', 'IDP_GOOGLE', 'Google', 10),
    ('IDENTITY_PROVIDER', 'IDP_GITHUB', 'GitHub', 20);

-- ---------------------------------------------------------------- ο πίνακας
CREATE TABLE user_identities (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT 'Primary key',
    user_id     BIGINT       NOT NULL COMMENT 'FK -> USERS. The GalAxis account this outside account logs in to',
    provider_id BIGINT       NOT NULL COMMENT 'FK -> CODE_LIST_VALUES. List: IDENTITY_PROVIDER (Outside services a user can log in with). Values: IDP_GOOGLE, IDP_GITHUB',
    -- Google: το «sub» του OpenID Connect· GitHub: το αριθμητικό id. Δεν αλλάζουν ποτέ, ενώ το email ναι.
    subject     VARCHAR(255) NOT NULL COMMENT 'Permanent id of the account at the provider (Google sub, GitHub id); the email can change there, this cannot',
    email       VARCHAR(150) NOT NULL COMMENT 'Verified email the provider gave when the account was linked, in lower case; for reference only, login goes by subject',
    last_login  DATETIME(6)  NULL COMMENT 'Last login through this provider (UTC); empty = linked but not used yet',
    created     DATETIME(6)  NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was created (UTC)',
    created_by  BIGINT       NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who created the row; 0 = system',
    updated     DATETIME(6)  NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was last changed (UTC)',
    updated_by  BIGINT       NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who last changed the row; 0 = system',
    CONSTRAINT pk_user_identities PRIMARY KEY (id),
    -- ένας λογαριασμός Google / GitHub ανήκει σε έναν μόνο χρήστη...
    CONSTRAINT uk_user_identities_subject UNIQUE (provider_id, subject),
    -- ...και κάθε χρήστης έχει το πολύ έναν από κάθε πάροχο
    CONSTRAINT uk_user_identities_user UNIQUE (user_id, provider_id),
    CONSTRAINT fk_user_identities_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_user_identities_provider FOREIGN KEY (provider_id) REFERENCES code_list_values (id),
    CONSTRAINT fk_user_identities_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_user_identities_updated_by FOREIGN KEY (updated_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Google and GitHub accounts linked to a user, so the user can log in with them instead of a password';

-- ---------------------------------------------------------------- triggers (όπως στο V7)
DELIMITER //

CREATE TRIGGER bi_user_identities BEFORE INSERT ON user_identities FOR EACH ROW
BEGIN
    SET NEW.created    = COALESCE(NEW.created, UTC_TIMESTAMP(6));
    SET NEW.created_by = COALESCE(NEW.created_by, 0);
    SET NEW.updated    = COALESCE(NEW.updated, NEW.created);
    SET NEW.updated_by = COALESCE(NEW.updated_by, NEW.created_by);
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.provider_id AND cl_code = 'IDENTITY_PROVIDER') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_identities.provider_id: not a value of list IDENTITY_PROVIDER';
    END IF;
END//

CREATE TRIGGER bu_user_identities BEFORE UPDATE ON user_identities FOR EACH ROW
BEGIN
    SET NEW.created = OLD.created;
    SET NEW.created_by = OLD.created_by;
    IF NEW.updated <=> OLD.updated THEN
        SET NEW.updated = UTC_TIMESTAMP(6);
        IF NEW.updated_by <=> OLD.updated_by THEN SET NEW.updated_by = 0; END IF;
    END IF;
    SET NEW.updated_by = COALESCE(NEW.updated_by, 0);
    IF NOT EXISTS (SELECT 1 FROM code_list_values WHERE id = NEW.provider_id AND cl_code = 'IDENTITY_PROVIDER') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'user_identities.provider_id: not a value of list IDENTITY_PROVIDER';
    END IF;
END//

DELIMITER ;
