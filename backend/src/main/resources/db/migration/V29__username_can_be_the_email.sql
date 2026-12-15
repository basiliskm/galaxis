-- V29__username_can_be_the_email.sql
-- Εγγραφή με Google ή GitHub χωρίς φόρμα (αίτημα χρήστη 14/12): το username του νέου λογαριασμού είναι
-- ολόκληρο το email του. Γι' αυτό το username χωρά όσο και το email (150).
--
-- Ένα username με @ το βάζει μόνο ο server, και είναι πάντα το email του ίδιου λογαριασμού: όταν αλλάζει
-- το email, το ακολουθεί. Όσα γράφει ο χρήστης μένουν 3-30 χαρακτήρες a-z 0-9 . _ -.

ALTER TABLE user_credentials
    MODIFY COLUMN username VARCHAR(150) NOT NULL
        COMMENT 'Login name, stored in lower case and unique regardless of case: 3-30 characters a-z 0-9 . _ - as typed by the user, or the email of the account itself for a sign-up with Google or GitHub';
