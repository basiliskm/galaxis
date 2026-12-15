-- V31__accounts_without_password.sql
-- Ένας λογαριασμός που γράφτηκε με Google ή GitHub δεν έχει κωδικό πρόσβασης (αίτημα χρήστη 15/12): το
-- password_hash μένει NULL, και ο χρήστης ορίζει τον πρώτο του κωδικό από τον λογαριασμό χωρίς τον τωρινό.

ALTER TABLE user_credentials
    MODIFY COLUMN password_hash VARCHAR(100) NULL
        COMMENT 'BCrypt hash with its salt inside; the plain password is never stored. NULL for an account made with Google or GitHub until the user sets a password';

-- Ως τώρα αυτοί οι λογαριασμοί πήραν έναν τυχαίο κωδικό που δεν ξέρει κανείς: είναι όσοι γράφτηκαν μαζί με
-- τον λογαριασμό του παρόχου τους και δεν έχουν αλλάξει κωδικό από τότε.
UPDATE user_credentials c
    JOIN users u ON u.id = c.user_id
    JOIN user_identities i ON i.user_id = c.user_id
SET c.password_hash = NULL
WHERE i.created < u.created + INTERVAL 5 SECOND
  AND c.password_changed < u.created + INTERVAL 5 SECOND;
