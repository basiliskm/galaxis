-- V32__conversations.sql
-- Συνομιλίες recruiter - υποψηφίου, σαν το Messenger (αίτημα χρήστη 15/12, docs/02 §28).
--
-- Αποφάσεις χρήστη:
--   * μόνο ο recruiter ξεκινά συνομιλία, και μόνο με υποψήφιο που έκανε αίτηση σε αγγελία της εταιρείας του·
--     μετά γράφουν και οι δύο·
--   * μία συνομιλία ανά ζευγάρι recruiter - υποψηφίου·
--   * «διαγραφή» = μόνο για μένα (conversation_participants.cleared_at)· όταν τη διαγράψουν και οι δύο,
--     τα παλιά μηνύματα και τα αρχεία τους σβήνονται οριστικά·
--   * σίγαση ανά συμμετέχοντα· ένα συνημμένο ανά μήνυμα, έως 5 MB·
--   * η διαγραφή ενός λογαριασμού σβήνει ολόκληρες τις συνομιλίες του, και για τους δύο.

-- ---------------------------------------------------------------- συνομιλίες
CREATE TABLE conversations (
    id              BIGINT      NOT NULL AUTO_INCREMENT COMMENT 'Primary key',
    uuid            BINARY(16)  NOT NULL COMMENT 'Public id of the conversation, used in the API and in URLs',
    recruiter_id    BIGINT      NOT NULL COMMENT 'FK -> USERS. The recruiter who started the conversation',
    candidate_id    BIGINT      NOT NULL COMMENT 'FK -> USERS. The candidate the recruiter writes to',
    -- η εταιρεία μένει ίδια ακόμη κι αν ο recruiter φύγει αργότερα από αυτήν
    company_id      BIGINT      NOT NULL COMMENT 'FK -> COMPANIES. The company the recruiter wrote for, shown to the candidate',
    last_message_at DATETIME(6) NULL COMMENT 'When the last message was sent (UTC), to sort the list; empty = no message yet',
    created         DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was created (UTC)',
    created_by      BIGINT      NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who created the row; 0 = system',
    updated         DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was last changed (UTC)',
    updated_by      BIGINT      NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who last changed the row; 0 = system',
    CONSTRAINT pk_conversations PRIMARY KEY (id),
    CONSTRAINT uk_conversations_uuid UNIQUE (uuid),
    CONSTRAINT uk_conversations_pair UNIQUE (recruiter_id, candidate_id),
    CONSTRAINT ck_conversations_two_people CHECK (recruiter_id <> candidate_id),
    CONSTRAINT fk_conversations_recruiter FOREIGN KEY (recruiter_id) REFERENCES users (id),
    CONSTRAINT fk_conversations_candidate FOREIGN KEY (candidate_id) REFERENCES users (id),
    CONSTRAINT fk_conversations_company FOREIGN KEY (company_id) REFERENCES companies (id),
    CONSTRAINT fk_conversations_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_conversations_updated_by FOREIGN KEY (updated_by) REFERENCES users (id),
    INDEX ix_conversations_candidate (candidate_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Private conversations between a recruiter and a candidate who applied to the company of the recruiter';

-- ---------------------------------------------------------------- ό,τι αφορά μόνο τον έναν
CREATE TABLE conversation_participants (
    id              BIGINT      NOT NULL AUTO_INCREMENT COMMENT 'Primary key',
    conversation_id BIGINT      NOT NULL COMMENT 'FK -> CONVERSATIONS. The conversation',
    user_id         BIGINT      NOT NULL COMMENT 'FK -> USERS. One of the two people of the conversation',
    is_muted        TINYINT(1)  NOT NULL DEFAULT 0 COMMENT 'No pop-up notice and no count in the menu bar for new messages (1: YES, 0: NO)',
    cleared_at      DATETIME(6) NULL COMMENT 'Deleted for this user at this moment (UTC): older messages are hidden from them; empty = never deleted',
    last_read_at    DATETIME(6) NULL COMMENT 'Messages up to this moment (UTC) are read by this user; empty = nothing read yet',
    created         DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was created (UTC)',
    created_by      BIGINT      NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who created the row; 0 = system',
    updated         DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was last changed (UTC)',
    updated_by      BIGINT      NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who last changed the row; 0 = system',
    CONSTRAINT pk_conversation_participants PRIMARY KEY (id),
    CONSTRAINT uk_conversation_participants UNIQUE (conversation_id, user_id),
    CONSTRAINT fk_conversation_participants_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id),
    CONSTRAINT fk_conversation_participants_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_conversation_participants_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_conversation_participants_updated_by FOREIGN KEY (updated_by) REFERENCES users (id),
    INDEX ix_conversation_participants_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='What each of the two people of a conversation set for themselves: mute, deleted for me, read up to';

-- ---------------------------------------------------------------- μηνύματα
CREATE TABLE messages (
    id                BIGINT        NOT NULL AUTO_INCREMENT COMMENT 'Primary key',
    conversation_id   BIGINT        NOT NULL COMMENT 'FK -> CONVERSATIONS. The conversation of the message',
    sender_id         BIGINT        NOT NULL COMMENT 'FK -> USERS. Who wrote the message',
    body              VARCHAR(4000) NULL COMMENT 'The text of the message, at most 4000 characters; empty = only a file',
    file_name         VARCHAR(255)  NULL COMMENT 'Original name of the attached file; empty = no file',
    file_content_type VARCHAR(100)  NULL COMMENT 'Type of the attached file, read from its first bytes (PDF, PNG, JPEG, WebP, Word, Excel)',
    file_size_bytes   BIGINT        NULL COMMENT 'Size of the attached file in bytes, at most 5 MB',
    file_storage_path VARCHAR(500)  NULL COMMENT 'Where the attached file lives on disk, relative to the upload folder',
    created           DATETIME(6)   NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the message was sent (UTC)',
    created_by        BIGINT        NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who created the row; 0 = system',
    updated           DATETIME(6)   NOT NULL DEFAULT (UTC_TIMESTAMP(6)) COMMENT 'When the row was last changed (UTC)',
    updated_by        BIGINT        NOT NULL DEFAULT 0 COMMENT 'FK -> USERS. User who last changed the row; 0 = system',
    CONSTRAINT pk_messages PRIMARY KEY (id),
    -- το συνημμένο υπάρχει ολόκληρο ή καθόλου
    CONSTRAINT ck_messages_file CHECK (
        (file_name IS NULL AND file_content_type IS NULL AND file_size_bytes IS NULL AND file_storage_path IS NULL)
        OR (file_name IS NOT NULL AND file_content_type IS NOT NULL AND file_size_bytes > 0 AND file_storage_path IS NOT NULL)),
    -- κάθε μήνυμα έχει κείμενο ή αρχείο
    CONSTRAINT ck_messages_not_empty CHECK (body IS NOT NULL OR file_name IS NOT NULL),
    CONSTRAINT fk_messages_conversation FOREIGN KEY (conversation_id) REFERENCES conversations (id),
    CONSTRAINT fk_messages_sender FOREIGN KEY (sender_id) REFERENCES users (id),
    CONSTRAINT fk_messages_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_messages_updated_by FOREIGN KEY (updated_by) REFERENCES users (id),
    INDEX ix_messages_conversation (conversation_id, created)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='Messages of the conversations, each with text, one attached file, or both';

-- ---------------------------------------------------------------- triggers (όπως στο V7)
DELIMITER //

CREATE TRIGGER bi_conversations BEFORE INSERT ON conversations FOR EACH ROW
BEGIN
    SET NEW.created    = COALESCE(NEW.created, UTC_TIMESTAMP(6));
    SET NEW.created_by = COALESCE(NEW.created_by, 0);
    SET NEW.updated    = COALESCE(NEW.updated, NEW.created);
    SET NEW.updated_by = COALESCE(NEW.updated_by, NEW.created_by);
END//

CREATE TRIGGER bu_conversations BEFORE UPDATE ON conversations FOR EACH ROW
BEGIN
    SET NEW.created = OLD.created;
    SET NEW.created_by = OLD.created_by;
    IF NEW.updated <=> OLD.updated THEN
        SET NEW.updated = UTC_TIMESTAMP(6);
        IF NEW.updated_by <=> OLD.updated_by THEN SET NEW.updated_by = 0; END IF;
    END IF;
    SET NEW.updated_by = COALESCE(NEW.updated_by, 0);
END//

CREATE TRIGGER bi_conversation_participants BEFORE INSERT ON conversation_participants FOR EACH ROW
BEGIN
    SET NEW.created    = COALESCE(NEW.created, UTC_TIMESTAMP(6));
    SET NEW.created_by = COALESCE(NEW.created_by, 0);
    SET NEW.updated    = COALESCE(NEW.updated, NEW.created);
    SET NEW.updated_by = COALESCE(NEW.updated_by, NEW.created_by);
END//

CREATE TRIGGER bu_conversation_participants BEFORE UPDATE ON conversation_participants FOR EACH ROW
BEGIN
    SET NEW.created = OLD.created;
    SET NEW.created_by = OLD.created_by;
    IF NEW.updated <=> OLD.updated THEN
        SET NEW.updated = UTC_TIMESTAMP(6);
        IF NEW.updated_by <=> OLD.updated_by THEN SET NEW.updated_by = 0; END IF;
    END IF;
    SET NEW.updated_by = COALESCE(NEW.updated_by, 0);
END//

CREATE TRIGGER bi_messages BEFORE INSERT ON messages FOR EACH ROW
BEGIN
    SET NEW.created    = COALESCE(NEW.created, UTC_TIMESTAMP(6));
    SET NEW.created_by = COALESCE(NEW.created_by, 0);
    SET NEW.updated    = COALESCE(NEW.updated, NEW.created);
    SET NEW.updated_by = COALESCE(NEW.updated_by, NEW.created_by);
END//

CREATE TRIGGER bu_messages BEFORE UPDATE ON messages FOR EACH ROW
BEGIN
    SET NEW.created = OLD.created;
    SET NEW.created_by = OLD.created_by;
    IF NEW.updated <=> OLD.updated THEN
        SET NEW.updated = UTC_TIMESTAMP(6);
        IF NEW.updated_by <=> OLD.updated_by THEN SET NEW.updated_by = 0; END IF;
    END IF;
    SET NEW.updated_by = COALESCE(NEW.updated_by, 0);
END//

DELIMITER ;
