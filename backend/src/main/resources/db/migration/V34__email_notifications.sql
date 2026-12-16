-- V34__email_notifications.sql
-- Email για κάθε νέα αίτηση, αλλαγή κατάστασης και νέο μήνυμα (αίτημα χρήστη 16/12, docs/02 §30).
--
-- Αποφάσεις χρήστη:
--   * το email φεύγει 5 λεπτά μετά το γεγονός, μόνο αν είναι ακόμη αδιάβαστο ΚΑΙ ο χρήστης δεν έχει ανοιχτή
--     την εφαρμογή εκείνη τη στιγμή· αλλιώς δεν φεύγει τίποτα·
--   * μαζεμένα: οι ειδοποιήσεις που έπεσαν μαζί σε ένα email, και ένα email ανά συνομιλία, ξανά μόνο αφού
--     τη διαβάσει·
--   * διακόπτης «Ειδοποιήσεις με email» στον λογαριασμό, ανοιχτός από προεπιλογή·
--   * στη γλώσσα του χρήστη.

-- ---------------------------------------------------------------- ο χρήστης
ALTER TABLE user_details
    ADD COLUMN language            CHAR(2)    NULL COMMENT 'Language of the emails: el or en, the last one chosen in the app; empty = en' AFTER github_username,
    ADD COLUMN email_notifications TINYINT(1) NOT NULL DEFAULT 1 COMMENT 'Emails for new applications, status changes and new messages (1: YES, 0: NO)' AFTER language,
    ADD CONSTRAINT ck_user_details_language CHECK (language IN ('el', 'en'));

-- ---------------------------------------------------------------- τι έχει ήδη κριθεί
-- Γράφεται όταν περάσουν τα 5 λεπτά, είτε έφυγε email είτε όχι, ώστε κάθε γεγονός να κρίνεται μία φορά.
ALTER TABLE notifications
    ADD COLUMN mail_checked_at DATETIME(6) NULL COMMENT 'When it was judged for an email (UTC), sent or not; empty = not yet' AFTER read_at,
    ADD INDEX ix_notifications_mail (mail_checked_at, created);

ALTER TABLE conversation_participants
    ADD COLUMN mail_checked_at DATETIME(6) NULL COMMENT 'Messages up to this moment (UTC) were judged for an email, sent or not; empty = none yet' AFTER last_read_at,
    ADD COLUMN mailed_at       DATETIME(6) NULL COMMENT 'When the last email about this conversation was sent (UTC); no new one until it is read; empty = never' AFTER mail_checked_at;
