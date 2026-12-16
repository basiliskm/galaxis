# Login / Signup και audit

*Σχέδιο 09/12/2026, εγκρίθηκε την ίδια μέρα και υλοποιήθηκε. Το κείμενο περιγράφει ό,τι υπάρχει
στον κώδικα, μαζί με τις αποφάσεις που δεν όριζε το αίτημα και τον λόγο της καθεμιάς.*

Πηγές:
- `prompt_login_signup.md`: το αίτημα.
- Το σχήμα χρηστών του BeST: `01_install.sql`, `BeST_Diagram.png` και η `auth_user_credentials`.
- Ο μηχανισμός audit του Captain: `AbstractEntity.kt`, `sql/03_tds_audit.sql` και `sql/31_tds_column_comments.sql`.

Απαντήσεις στις τρεις ερωτήσεις της έγκρισης:
- **Α:** οι ρόλοι μένουν CANDIDATE / RECRUITER / ADMIN.
- **Β:** οι κατηγορίες θέσεων γίνονται η λίστα `JOB_CATEGORY` και ο πίνακας `categories` καταργείται.
- **Γ:** audit, σχόλια και λίστες αντί για ENUM / CHECK μπαίνουν σε **όλους** τους πίνακες τώρα.

---

## 1. Πριν και μετά

| | πριν | τώρα |
| --- | --- | --- |
| Χρήστης | ένας πίνακας `users` με `email`, `password`, `role` (CHECK) και `active` | ταυτότητα στο `users`, και τα υπόλοιπα στα `user_details`, `user_credentials`, `user_roles` και `user_log` (§5) |
| Login | μόνο με email | με **username ή email** (το «@» τα ξεχωρίζει) |
| Λίστες | `ENUM` / `CHECK` με κείμενο και πίνακας `categories` | κάθε λίστα είναι FK σε `code_list_values` |
| Audit | `created_at` / `updated_at`, χωρίς το «ποιος» | `created`, `created_by`, `updated`, `updated_by` σε **κάθε** πίνακα, από το backend **και** από triggers |
| JWT | `sub` = uuid και `role` | `sub` = uuid, `userId`, `roles`, `iss` = galaxis |
| Logout | μόνο τοπικά στον browser | `POST /api/auth/logout`: ο server ακυρώνει τα tokens |
| Ιστορικό | κανένα | `user_log` με LOGIN_OK, LOGIN_FAIL, LOGOUT και SIGNUP, μαζί με IP και browser |

Stack (δεν άλλαξε):
- **Βάση:** MySQL 8 στο Docker, στη θύρα 3307. Το σχήμα το φτιάχνει μόνο το Flyway, και το Hibernate τρέχει σε `validate`.
- **Backend:** Spring Boot 4.1 με Java 21.
- **Frontend:** Angular.

## 2. Πώς πέρασε ο μηχανισμός του Captain στο Spring και τη MySQL

| Captain (Quarkus / Oracle) | GalAxis (Spring / MySQL) |
| --- | --- |
| `AbstractEntity.kt` με `@PrePersist` / `@PreUpdate` | `AbstractEntity` με τα `@CreatedDate`, `@CreatedBy`, `@LastModifiedDate` και `@LastModifiedBy` του Spring Data. Ίδιο αποτέλεσμα, και είναι ο τρόπος που ήδη χρησιμοποιούσε το project. |
| ο χρήστης από το claim `userId` του JWT, μέσω CDI | το `AuditorAware` (στο `JpaAuditingConfig`) παίρνει τον `User` που έβαλε στο `SecurityContext` το `JwtAuthenticationFilter` |
| χωρίς token → `1` | χωρίς token → ο χρήστης **system**, με **ID = 0** (§4.1) |
| sequence + trigger `BIU_<πίνακας>` για το ID | `AUTO_INCREMENT`. Η MySQL δεν έχει sequences, και το AUTO_INCREMENT κάνει ακριβώς τη δουλειά «βάλε ID αν λείπει». |
| trigger με `NVL(:new.created_by, …)` | triggers `biu_<πίνακας>` (BEFORE INSERT) και `bu_<πίνακας>` (BEFORE UPDATE), με `COALESCE` προς το 0 |
| `COMMENT ON COLUMN` | `COMMENT '…'` σε κάθε στήλη και `COMMENT = '…'` σε κάθε πίνακα. Φαίνονται στο `information_schema` και στο IntelliJ. |

**Ο trigger στο UPDATE.** Στη MySQL, όταν ένα UPDATE δεν αγγίζει το `updated_by`, ο trigger βλέπει
στο `NEW.updated_by` την παλιά τιμή. Ένα σκέτο `COALESCE` λοιπόν δεν καταλαβαίνει τίποτα.

Ο κανόνας είναι: **αν το UPDATE δεν άλλαξε ούτε το `updated` ούτε το `updated_by`, ήρθε από έξω**
(π.χ. από το IntelliJ). Τότε ο trigger βάζει `updated = UTC_TIMESTAMP(6)` και `updated_by = 0`.

Το backend αλλάζει πάντα και τα δύο, με ακρίβεια μικροδευτερολέπτου. Έτσι οι εγγραφές του μένουν
όπως τις έγραψε. Το `created` και το `created_by` δεν ξαναγράφονται ποτέ σε UPDATE.

**Τιμή της σωστής λίστας.** Ένα FK προς `code_list_values` δεν εμποδίζει, από μόνο του, να μπει
ρόλος σε πεδίο κατάστασης. Γι' αυτό ο trigger κάθε πίνακα ελέγχει ότι η τιμή ανήκει στη σωστή
λίστα, και αλλιώς σταματά με `SIGNAL` και μήνυμα «not a value of list X». Το backend κάνει τον
ίδιο έλεγχο νωρίτερα:
- οι converters των enums ψάχνουν με `(cl_code, ucode)`·
- το `CodeListService.requireActiveValue` ελέγχει τα ids που στέλνει η οθόνη.

## 3. Διαφορές από το BeST

| BeST | Εδώ | Γιατί |
| --- | --- | --- |
| `USERS.ROLE_ID`, `TYPE_ID`, `ACTIVE`, `ISADMIN` | οι ρόλοι στο `user_roles`, η κατάσταση στο `user_details.active_id` | το `users` κρατά μόνο την ταυτότητα· ο ρόλος και η κατάσταση είναι τιμές λίστας |
| password σε **καθαρό κείμενο** | `password_hash` με **BCrypt** (strength 12, το salt είναι μέσα στο hash) | κανόνας του αιτήματος |
| `CREATED_BY` = ο ίδιος ο νέος χρήστης στο signup | `CREATED_BY` = **system** | στο signup δεν υπάρχει συνδεδεμένος χρήστης. Τον λογαριασμό τον φτιάχνει το σύστημα, και ο νέος χρήστης φαίνεται ήδη από το `user_id`. |
| το `CODE_LIST.CODE` είναι PK | `id` PK + `code` UNIQUE | ο γενικός κανόνας «κάθε πίνακας έχει ID». Το `cl_code` δείχνει στο `code`, με FK σε κλειδί UNIQUE. |
| `CODE_LIST_VALUES.CODE` και `UCODE` | μόνο `ucode` | δύο κωδικοί για την ίδια τιμή σημαίνουν διπλή πηγή |
| `USER_LOG`: μόνο `USER_ID` και `LOG_DATE`, μόνο στις επιτυχίες | + `event_id`, `ip`, `user_agent`, και οι αποτυχίες με άγνωστο χρήστη | το αίτημα |
| login με `UPPER(username)` | username και email **αποθηκεύονται με μικρά** | αρκεί ένας unique index, χωρίς συνάρτηση |

## 4. Αποφάσεις που δεν ορίζει το αίτημα

**Βάση**

1. **System = ID 0.** Το ID 1 είναι ήδη ο admin, και στη βάση του σπιτιού και σε αυτό το laptop.
   Αν τον μετακινούσαμε, θα έσπαγαν τα FK των αιτήσεων και των αγγελιών.
   - Το 0 μπαίνει από το migration με `NO_AUTO_VALUE_ON_ZERO`, και το `mysqldump` το κρατά.
   - Ο system **δεν μπορεί να κάνει login**: δεν έχει γραμμή στο `user_credentials`, και ένας trigger το απαγορεύει.
   - Δεν φαίνεται στη λίστα χρηστών του admin, και δεν απενεργοποιείται (απαντά «δεν βρέθηκε»).
2. **Ονόματα με μικρά** (`code_list_values`, `created_by`), όπως όλο το V1. Η MySQL του Docker
   τρέχει σε Linux, άρα ξεχωρίζει πεζά από κεφαλαία στα ονόματα πινάκων.
3. **Πρόθεμα στα UCODE** (`ACC_`, `EMP_`, `ROLE_`, `CAT_`, `WM_`, `ET_`, `JOB_`, `APPL_`). Το UCODE
   είναι μοναδικό σε **όλες** τις λίστες, και ένα σκέτο `ACTIVE` θα έπιανε τη λέξη για πάντα.
4. **Το UCODE και η λίστα μιας τιμής δεν αλλάζουν ποτέ** (τα κλειδώνει trigger). Μια τιμή που δεν
   χρειάζεται πια αποσύρεται με `active = 0`. Ο κώδικας ψάχνει με αυτά τα δύο, άρα αλλαγή τους
   θα έσπαγε σιωπηλά κάθε εγγραφή που τα χρησιμοποιεί.
5. **Ετικέτες λιστών.** Το `description` στη βάση είναι αγγλικά και χρησιμεύει ως εφεδρεία. Η
   οθόνη μεταφράζει με κλειδί `codeList.<UCODE>`· όπου δεν υπάρχει κλειδί, δείχνει το `description`.
   - Οι τιμές του EMPLOYMENT_STATUS έχουν κλειδιά.
   - Οι κατηγορίες δεν έχουν: τις γράφει ο admin από την οθόνη, και πρέπει να φαίνονται αμέσως, χωρίς νέο build.
6. **Οι κατηγορίες που φτιάχνει ο admin** παίρνουν:
   - UCODE `CAT_` + το όνομα με κεφαλαία λατινικά και ψηφία, και `_2`, `_3` αν ο κωδικός υπάρχει ήδη·
   - θέση `max + 10`, ώστε να χωράει τιμή ανάμεσα.

   Ίδιο όνομα με υπάρχουσα κατηγορία δεν δεκτό (`CategoryAlreadyExists`). Το migration έδωσε
   `CAT_<id>` στις κατηγορίες με ελληνικό όνομα (π.χ. «Ανάπτυξη Παιχνιδιών» → `CAT_12`).
7. **Τα στοιχεία του domain μένουν, το audit μπαίνει δίπλα.** Τα `interviews.scheduled_by_id` και
   `application_status_changes.changed_by_id` απαντούν στο «ποιος έκανε την πρόταση», όχι στο
   «ποιος έγραψε τη γραμμή».
   - Το `job_postings.created_by_id` έγινε **`author_id`**, γιατί δίπλα στο νέο `created_by` θα μπέρδευε.
   - Στα υπάρχοντα δεδομένα, το `created_by` πήρε τον συντάκτη ή αυτόν που έκανε την αλλαγή. Όπου η αλλαγή ήταν του συστήματος, πήρε 0.

**Λογαριασμοί και login**

8. **Username.** 3–30 χαρακτήρες από τα `A-Z a-z 0-9 . _ -`, αποθηκευμένο με μικρά, χωρίς «@»
   για να ξεχωρίζει από το email.
   - Οι υπάρχοντες χρήστες πήραν το κομμάτι του email πριν από το «@».
   - Όπου συγκρούεται: `<αρχή>_<id>`.
   - Όπου μένουν λιγότεροι από 3 χαρακτήρες (π.χ. ελληνικό email): `user_<id>`.
   - Σε **νέα** βάση, ο admin του `.env` παίρνει `ADMIN_USERNAME`, με προεπιλογή `admin`. Σε
     υπάρχουσα βάση, παίρνει username από το email του, όπως όλοι. Π.χ. `admin@galaxis.local` → `admin`.
9. **Signup → `ACC_ACTIVE`**, όχι PENDING: δεν υπάρχει υπηρεσία email για επιβεβαίωση. Η τιμή
   `ACC_PENDING` υπάρχει στη λίστα για όταν αποκτήσουμε.
10. **Δικό μας login αντί για `DaoAuthenticationProvider`.** Το Spring ελέγχει το «ανενεργός»
    **πριν** από τον κωδικό, οπότε θα έλεγε σε οποιονδήποτε ποιοι λογαριασμοί υπάρχουν. Το
    `AuthenticationService` ελέγχει πρώτα τον κωδικό.
    - Άγνωστος χρήστης, λάθος κωδικός και προσωρινό κλείδωμα δίνουν το **ίδιο**
      `INVALID_CREDENTIALS` με το ίδιο μήνυμα.
    - Για άγνωστο χρήστη τρέχει έλεγχος BCrypt σε ψεύτικο hash, ώστε και ο χρόνος απάντησης να
      είναι ίδιος.
    - Μόνο με **σωστό** κωδικό λέμε «ο λογαριασμός είναι ανενεργός» (`ACCOUNT_DISABLED`).
11. **Κλείδωμα:** 5 συνεχόμενες αποτυχίες κλειδώνουν το login για 15 λεπτά (`locked_until`), και
    το κλείδωμα λήγει μόνο του. Το `ACC_LOCKED` μένει για κλείδωμα από τον admin, χωρίς λήξη.
    Αντίτιμο: όποιος ξέρει ένα username μπορεί να το κλειδώνει για 15 λεπτά.
12. **Το `user_log` δεν κρατά το username που δοκιμάστηκε** σε αποτυχία με άγνωστο χρήστη. Η
    γραμμή γράφεται με `user_id` κενό, γιατί συχνά κάποιος γράφει κατά λάθος τον κωδικό του στο
    πεδίο του username.
13. **IP από το `getRemoteAddr()`**, όχι από το `X-Forwarded-For`: δεν υπάρχει proxy μπροστά από
    το backend, και αν εμπιστευόμασταν το header, ο καθένας θα έγραφε στο ιστορικό όποια IP ήθελε.
    Το user agent κόβεται στους 500 χαρακτήρες.
14. **Ποιος γράφεται στο audit.** Login και signup γίνονται χωρίς token, άρα χρεώνονται στον
    **system** (0), όπως και η ενημέρωση του `last_login`. Το logout γίνεται με token, άρα
    χρεώνεται στον ίδιο τον χρήστη.

**Tokens**

15. **JWT:** `sub` = uuid, `userId` = id, `roles` = UCODEs (π.χ. `ROLE_CANDIDATE`), `iss` = galaxis.
    Η λήξη έμεινε όπως ήταν.
    - Το `userId` το ζητά το αίτημα, όπως στο Captain.
    - Το payload το διαβάζει ο browser, άρα το εσωτερικό id δεν είναι πια κρυφό. Δεν είναι μυστικό, απλώς σπάει τον κανόνα «το id μένει μέσα».
    - Η οθόνη παίρνει τον ρόλο από την απάντηση του login, όχι από το token· τα δικαιώματα τα ελέγχει πάντα ο server.
16. **Logout.** Το JWT δεν ακυρώνεται μόνο του. Το logout γράφει στο
    `user_credentials.tokens_valid_after` την ώρα του logout. Το φίλτρο, που ήδη ξαναδιαβάζει τον
    χρήστη σε κάθε αίτημα, απορρίπτει όσα tokens εκδόθηκαν πριν από αυτή την ώρα (`TOKEN_REVOKED`).
    - Το `iat` του JWT έχει ακρίβεια δευτερολέπτου, άρα η ώρα στρογγυλεύεται **προς τα πάνω** στο
      επόμενο δευτερόλεπτο. Χωρίς αυτό, ένα token του ίδιου δευτερολέπτου θα επιζούσε.
    - Αντίτιμο 1: το logout βγάζει τον χρήστη από **όλες** τις συσκευές.
    - Αντίτιμο 2: ένα login μέσα στο ίδιο δευτερόλεπτο με το logout χρειάζεται δεύτερη προσπάθεια.
    - Το ίδιο πεδίο θα χρησιμεύσει και στην αλλαγή κωδικού.
17. **Το logout στην οθόνη δεν περιμένει τον server.** Ο χρήστης αποσυνδέεται τοπικά αμέσως, και
    η κλήση φεύγει στο παρασκήνιο. Αν δεν απαντήσει ο server (π.χ. χωρίς δίκτυο), το token
    απλώς λήγει στην ώρα του.
    - Ένα 401 σε άλλη κλήση σημαίνει λήξη, logout από άλλη συσκευή ή απενεργοποίηση. Τότε το
      session καθαρίζει μόνο τοπικά και ο χρήστης πάει στο login, χωρίς δεύτερη κλήση logout.
18. **`GET /api/code-lists/{code}` είναι ανοιχτό**, χωρίς login. Η φόρμα εγγραφής το χρειάζεται
    πριν υπάρξει λογαριασμός. Δίνει μόνο ενεργές τιμές, με τη σειρά τους. Ο κωδικός της λίστας
    δεν κάνει διάκριση πεζών / κεφαλαίων, και άγνωστη λίστα δίνει 404.

**Hibernate**

19. **EntityGraphs αντί για lazy.** Το Hibernate δεν μπορεί να φορτώσει lazy την αντίστροφη
    πλευρά ενός `@OneToOne(mappedBy)`, άρα τα `details` και `credential` θα έρχονταν με ένα
    ερώτημα ανά χρήστη.
    - Τα repositories τα φέρνουν μαζί με τον χρήστη μέσω EntityGraph: στη λίστα αγγελιών, στις
      αιτήσεις και στη λίστα χρηστών.
    - Με `open-in-view=false`, το φίλτρο φορτώνει μαζί με τον χρήστη ό,τι θα διαβάσει το αίτημα:
      details, λίστες, credential και ρόλους.

## 5. Οι πίνακες

Όλοι οι πίνακες έχουν τα audit πεδία:
- `created DATETIME(6)` και `updated DATETIME(6)`, σε UTC·
- `created_by` και `updated_by`, `BIGINT NOT NULL DEFAULT 0`, με FK → `users.id` και index.

Παρακάτω δεν τα ξαναγράφω. Κάθε πίνακας και κάθε στήλη έχει σχόλιο (`V8`).

```
code_list ──< code_list_values ──┬── user_details.active_id / employment_status_id
                                 ├── user_job_categories.job_category_id   (από το V10)
                                 ├── companies.city_id                     (από το V12)
                                 ├── user_roles.role_id
                                 ├── user_log.event_id
                                 ├── job_postings.category_id / work_mode_id / employment_type_id / status_id
                                 └── applications.status_id, application_status_changes.from/to_status_id
users ──1:1── user_details
      ──1:1── user_credentials
      ──1:N── user_roles
      ──1:N── user_job_categories (1 έως 3 ειδικότητες του υποψηφίου, από το V10)
      ──1:N── user_log            (user_id κενό σε αποτυχία με άγνωστο χρήστη)
```

**code_list**: μία γραμμή ανά λίστα

| στήλη | τύπος | σχόλιο |
| --- | --- | --- |
| id | BIGINT PK | Primary key |
| code | VARCHAR(30) UNIQUE | Stable list key used by the code, e.g. APP_ROLES |
| description | VARCHAR(200) | What the list holds |
| editable | TINYINT(1) | The admin may change its values (1: YES, 0: NO), από το V12 |

**code_list_values**: μία γραμμή ανά τιμή

| στήλη | τύπος | σχόλιο |
| --- | --- | --- |
| id | BIGINT PK | Primary key |
| cl_code | VARCHAR(30) FK | FK -> CODE_LIST. The list this value belongs to |
| ucode | VARCHAR(50) UNIQUE | Stable value key the code searches by, e.g. ROLE_ADMIN |
| description | VARCHAR(200) | English name of the value: «Όνομα (ENG)» (V16) |
| description_el | VARCHAR(200) NULL | Greek name of the value: «Όνομα (GR)»· κενό = το αγγλικό (V14, για όλες τις λίστες από το V16) |
| icon | VARCHAR(40) NULL | Icon of the value on the screen: a key of the icon set of the frontend (V14) |
| map_x, map_y | INT NULL | Position of a city on the home map, 400 × 340, both or none (V14) |
| display_order | INT | Position of the value in dropdowns |
| active | TINYINT(1) | Value can be chosen for new records (1: YES, 0: NO) |

**users**: μόνο η ταυτότητα — `id`, `uuid` (BINARY(16) UNIQUE, ο δημόσιος κωδικός στο API, στα
URLs και στο `sub` του JWT), `firstname`, `lastname`.

**user_details**

| στήλη | τύπος | σχόλιο |
| --- | --- | --- |
| user_id | BIGINT FK UNIQUE | FK -> USERS. One row per user |
| email | VARCHAR(150) UNIQUE | Contact and login email, stored in lower case |
| employment_status_id | BIGINT FK, κενό | List: EMPLOYMENT_STATUS |
| active_id | BIGINT FK | List: ACTIVE_STATUS |

Το `employment_status_id` είναι προαιρετικό, γιατί ο admin και οι recruiters δεν το έχουν.
Από τις 14/12 είναι προαιρετικό και για τον υποψήφιο (§25).

**user_job_categories** (από το `V10`, 10/12): οι ειδικότητες του υποψηφίου, 1 έως 3 (απόφαση
χρήστη)· από τις 14/12 0 έως 3 (§25). Ως το `V9` ήταν μία, στη στήλη `user_details.job_category_id`· το `V10` τη μετέφερε εδώ
και την έσβησε.

| στήλη | τύπος | σχόλιο |
| --- | --- | --- |
| user_id | BIGINT FK | FK -> USERS. The candidate who has the specialisation |
| job_category_id | BIGINT FK | List: JOB_CATEGORY |

- `UNIQUE (user_id, job_category_id)`: η ίδια ειδικότητα μία φορά.
- Το «το πολύ 3» το ελέγχουν το DTO (`@Size(max = 3)`), ο `User.changeProfile` και ο trigger
  `bi_user_job_categories`. Το «τουλάχιστον 1» μόνο η εφαρμογή, γιατί ισχύει μόνο για υποψηφίους.

**user_credentials**

| στήλη | τύπος | σχόλιο |
| --- | --- | --- |
| user_id | BIGINT FK UNIQUE | FK -> USERS. Owner of the login |
| username | VARCHAR(30) UNIQUE | Login name, lower case |
| password_hash | VARCHAR(100) | BCrypt hash with its salt |
| last_login | DATETIME(6), κενό | Last successful login |
| failed_attempts | INT | Consecutive failed logins since the last success |
| locked_until | DATETIME(6), κενό | Login refused until this moment |
| password_changed | DATETIME(6) | When the password was last set |
| tokens_valid_after | DATETIME(6), κενό | Tokens issued before this moment are rejected (logout) |

**user_roles**:
- `user_id` (FK -> USERS) και `role_id` (λίστα APP_ROLES), με UNIQUE (`user_id`, `role_id`).
- Από το `V11` (10/12): **ένας τύπος** ανά χρήστη, `ROLE_CANDIDATE` (υποψήφιος) ή `ROLE_RECRUITER`
  (εργοδότης), και το `ROLE_ADMIN` **ως δικαίωμα** δίπλα του. Ένας σκέτος διαχειριστής έχει μόνο
  `ROLE_ADMIN`. Ο trigger `bi_user_roles` / `bu_user_roles` αρνείται δεύτερο τύπο.
- Στο API: `type` (`CANDIDATE` / `RECRUITER` / `null`) και `admin` (true / false), αντί για ένα `role`.
- Η εταιρεία του εργοδότη είναι στο `recruiter_profiles` (`company_id NOT NULL`)· ο υποψήφιος δεν
  έχει γραμμή εκεί.

**companies** (στήλες από το `V11`): `vat_number CHAR(9)` (ΑΦΜ, UNIQUE, CHECK 9 ψηφία, κενό στις
παλιές εταιρείες), `email`, `phone`, `address`, `logo_path`. Η πόλη της έδρας είναι από το `V12`
τιμή της λίστας `CITY` (`city_id`, FK + έλεγχος λίστας στους triggers), αντί για το ελεύθερο
κείμενο `city` του `V11`. Το όνομα είναι μοναδικό χωρίς
διάκριση πεζών-κεφαλαίων και τόνων (collation `utf8mb4_0900_ai_ci`), και ο trigger κόβει τα περιττά
κενά, οπότε «Skroutz», « SKROUTZ » και «Skroútz» είναι η ίδια εταιρεία.

**user_details.avatar_path** (από το `V11`): η εικόνα προφίλ, σχετικά με τον φάκελο των uploads.

**user_details.cv_file_name / cv_size_bytes / cv_storage_path** (από το `V26`): το βιογραφικό του
λογαριασμού· ή όλα κενά ή όλα γεμάτα (`ck_user_details_cv`). Μόνο υποψήφιοι (§22).

**user_log**:
- `user_id` (FK, κενό) και `log_date DATETIME(6)`.
- `event_id` (λίστα LOGIN_EVENTS).
- `ip VARCHAR(45)`, που χωρά και IPv6, και `user_agent VARCHAR(500)`.
- Index (`user_id`, `log_date`).

## 6. Οι λίστες

| λίστα | τιμές |
| --- | --- |
| `APP_ROLES` | `ROLE_CANDIDATE` · `ROLE_RECRUITER` · `ROLE_ADMIN` |
| `ACTIVE_STATUS` | `ACC_ACTIVE` · `ACC_INACTIVE` · `ACC_PENDING` · `ACC_LOCKED` |
| `EMPLOYMENT_STATUS` | `EMP_FULL_TIME` · `EMP_PART_TIME` · `EMP_CONTRACTOR` · `EMP_FREELANCER` · `EMP_UNEMPLOYED` · `EMP_STUDENT` |
| `JOB_CATEGORY` | οι 11 κατηγορίες του V2 (`CAT_BACKEND`, `CAT_DATA_AI`, …) + όσες είχε προσθέσει ο admin |
| `LOGIN_EVENTS` | `LOGIN_OK` · `LOGIN_FAIL` · `LOGOUT` · `SIGNUP` · `PASSWORD_RESET` (V9) |
| `WORK_MODE` | `WM_ON_SITE` · `WM_HYBRID` · `WM_REMOTE` |
| `EMPLOYMENT_TYPE` | `ET_FULL_TIME` · `ET_PART_TIME` · `ET_INTERNSHIP` |
| `JOB_STATUS` | `JOB_DRAFT` · `JOB_OPEN` · `JOB_FILLED` · `JOB_CLOSED` |
| `APPLICATION_STATUS` | `APPL_SUBMITTED` · `APPL_SCREENING` · `APPL_INTERVIEW` · `APPL_OFFERED` · `APPL_HIRED` · `APPL_DECLINED` · `APPL_REJECTED` · `APPL_WITHDRAWN` |
| `VERIFICATION_PURPOSE` | `VER_SIGNUP` · `VER_PASSWORD_RESET` (V9, §12) |
| `CITY` | `CITY_ATHENS` · `CITY_THESSALONIKI` · `CITY_PATRAS` · `CITY_HERAKLION` · `CITY_LARISSA` · `CITY_IOANNINA` (V12) + όσες προσθέσει ο admin |
| `TECH_GROUP` | `TG_LANGUAGE` · `TG_FRAMEWORK` · `TG_DATABASE` · `TG_TOOL` (V20) · `TG_AI` (V22, §19) |
| `TECHNOLOGY` | 55 τιμές `TECH_*` (Java, Kotlin, PL/SQL, Vue.js, Oracle, Oracle APEX, Docker, Claude, ChatGPT…), κάθε μία σε μια ομάδα του `TECH_GROUP` (V20–V22, §19) |

Ακριβής κατάλογος με σειρά και περιγραφές: `V3__code_lists.sql`. Στη Java, τα enums
(`Role`, `AccountStatus`, `WorkMode`, …) αντιστοιχούν σε τιμές μέσω converters, με UCODE =
πρόθεμα + όνομα του enum.

**Ο admin αλλάζει τις λίστες** (V12, αίτημα χρήστη 10/12, καρτέλα «Λίστες» στη σελίδα του admin):
- **Ποιες:** μόνο όσες δεν είναι δεμένες με enum (`code_list.editable = 1`): `JOB_CATEGORY`,
  `EMPLOYMENT_STATUS`, `CITY`. Οι υπόλοιπες φαίνονται, αλλά δεν αλλάζουν: ο κώδικας εξαρτάται από
  κάθε τιμή τους (μια νέα τιμή δεν θα σήμαινε τίποτα, μια απενεργοποίηση θα έσπαγε τη ροή), και τα
  ονόματά τους στην οθόνη έρχονται από τις μεταφράσεις του frontend.
- **Τι αλλάζει:** νέα τιμή (στο τέλος, ucode = πρόθεμα της λίστας + το όνομα με λατινικά, π.χ.
  «Volos» ή «Βόλος» → `CITY_VOLOS`), όνομα, σειρά, ενεργή / ανενεργή. Το ucode δεν αλλάζει
  ποτέ (το φυλά ο trigger `bu_code_list_values`), οπότε μια μετονομασία δεν αγγίζει τις εγγραφές.
- **Διαγραφή (κανόνας του χρήστη):** τιμή που τη χρησιμοποιεί έστω μία εγγραφή δεν διαγράφεται, μόνο
  απενεργοποιείται: δεν προσφέρεται πια στις φόρμες, και όσες εγγραφές την έχουν την κρατούν. Μια
  αχρησιμοποίητη τιμή διαγράφεται κανονικά. Η χρήση μετριέται σε όλα τα FK της βάσης προς το
  `code_list_values` (από το `information_schema`, οπότε ένας νέος πίνακας με λίστα μετρά αμέσως),
  και το FK της βάσης αρνείται τη διαγραφή ούτως ή άλλως.
- **Η τελευταία ενεργή τιμή** μιας λίστας ούτε απενεργοποιείται ούτε διαγράφεται: ένα υποχρεωτικό
  dropdown (π.χ. στην εγγραφή) θα έμενε άδειο.
- **Δύο ονόματα ανά τιμή** (τελική απόφαση χρήστη 10/12, `V16`): «Όνομα (ENG)» = `description` και
  «Όνομα (GR)» = `description_el`, σε **κάθε** λίστα. Η οθόνη δείχνει αυτό της γλώσσας της (pipe
  `localName`, `I18nService.name`), και ένα κενό ελληνικό όνομα δείχνει το αγγλικό. Το `V16`
  συμπλήρωσε τα ελληνικά όλων των αρχικών τιμών, με τις λέξεις των μεταφράσεων της οθόνης. Οι
  κατηγορίες στέλνουν `name` / `nameEl`, οι αγγελίες `categoryName` / `categoryNameEl`, και το email
  καλωσορίσματος γράφει τις ειδικότητες στη γλώσσα της εγγραφής.
- **Ιστορικό: ένα όνομα ανά τιμή** (ενδιάμεση απόφαση 10/12, `V13`, που την άλλαξε το `V16`): το `description` φαίνεται όπως είναι σε
  όλες τις γλώσσες. Οι αρχικές τιμές μένουν στα αγγλικά (Full-time, Athens…). Το `V12` είχε και
  ελληνικό όνομα (`description_el`), που το `V13` σβήνει. Τα παλιά κλειδιά `codeList.EMP_*` του
  frontend έφυγαν: η οθόνη δείχνει ό,τι γράφει ο admin.
- **Εικονίδιο, ελληνικό όνομα, θέση στον χάρτη** (αιτήματα χρήστη 10/12, `V14`): κάθε λίστα έχει
  όσα χρειάζεται, και η οθόνη του admin δείχνει μόνο αυτά.
  - **Ειδικότητες:** εικονίδιο. Ο admin το διαλέγει από ένα σύνολο έτοιμων εικονιδίων του frontend
    (`shared/category-icons.ts`), σε επιλογέα που ανοίγει με κουμπί. Η βάση κρατά μόνο το κλειδί (π.χ. `server`), ενώ κενό ή άγνωστο
    κλειδί σημαίνει το αστέρι. Νέο εικονίδιο = μια γραμμή εκεί και το όνομά του (`icon.<κλειδί>`)
    στις μεταφράσεις.
  - **Πόλεις:** θέση στον χάρτη της αρχικής (`map_x`, `map_y`). Ο admin ορίζει τη θέση με κλικ στον ίδιο
    χάρτη.
  - **Ο χάρτης έχει την Ελλάδα στο φόντο** (`shared/greece-map.ts`): απλοποιημένο περίγραμμα από
    γεωγραφικές συντεταγμένες, με την ίδια προβολή που δίνει τις θέσεις των πόλεων. Το `V15` έβαλε
    τις έξι αρχικές πόλεις στις πραγματικές τους θέσεις.
  - **Οι κλειδωμένες λίστες** (με enum) φαίνονται χωριστά στην καρτέλα, μόνο όταν ο admin ανοίξει
    την ομάδα τους.
  - Ο χάρτης της αρχικής δείχνει **κάθε ενεργή πόλη με θέση**. Μια πόλη χωρίς θέση φαίνεται μόνο
    στη λίστα και στα chips.
  - Οι γραμμές του αστερισμού ενώνουν κάθε πόλη με την κοντινότερη (ελάχιστο συνδετικό δέντρο).
  - Η πόλη φιλτράρει τις αγγελίες με το id της (`cityId`), από το `V25` (§21).

## 7. Τα migrations

| αρχείο | τι κάνει |
| --- | --- |
| `V3__code_lists.sql` | `code_list`, `code_list_values` και οι λίστες |
| `V4__identity_tables.sql` | ο system (0), τα `user_details`, `user_credentials`, `user_roles` και `user_log`. Μεταφέρει email, hash, ρόλο και κατάσταση των υπαρχόντων χρηστών, και μετά σβήνει τις στήλες τους από το `users`. |
| `V5__lists_in_existing_tables.sql` | ENUM / CHECK → ids λίστας στις αγγελίες, τις αιτήσεις και το ιστορικό τους· `categories` → `JOB_CATEGORY` |
| `V6__audit_columns.sql` | τα audit πεδία σε όλους τους πίνακες, γεμάτα από τα υπάρχοντα δεδομένα· `created_by_id` → `author_id` |
| `V7__audit_triggers.sql` | οι triggers του audit και ο έλεγχος λίστας |
| `V8__comments.sql` | σχόλιο σε κάθε πίνακα και κάθε στήλη |
| `V9__verification_codes.sql` | ο πίνακας `verification_codes` και η λίστα `VERIFICATION_PURPOSE`, για τον κωδικό στο email (§12) |
| `V10__user_job_categories.sql` | ο πίνακας `user_job_categories` (1 έως 3 ειδικότητες)· μεταφέρει το `user_details.job_category_id` και μετά το σβήνει, με νέους triggers στο `user_details` |
| `V11__company_profile_avatar_and_user_type.sql` | ΑΦΜ, επικοινωνία, έδρα και λογότυπο στην εταιρεία· `avatar_path` στον χρήστη· ένας τύπος ανά χρήστη και ROLE_ADMIN ως δικαίωμα (triggers του `user_roles`), καθαρό όνομα εταιρείας (triggers του `companies`) |
| `V12__editable_code_lists_and_city.sql` | `code_list.editable` (ποιες λίστες αλλάζει ο admin), `code_list_values.description_el`, η λίστα `CITY`, και `companies.city` → `city_id` με νέους triggers στο `companies` |
| `V13__one_name_per_list_value.sql` | σβήνει το `description_el`: ένα όνομα ανά τιμή, ίδιο σε όλες τις γλώσσες |
| `V14__list_value_icon_greek_name_and_map.sql` | `icon` (οι ειδικότητες), `description_el` και `map_x` / `map_y` (οι πόλεις), με CHECK και τις αρχικές τιμές |
| `V15__cities_on_the_map_of_greece.sql` | μόνο δεδομένα: οι έξι πόλεις στις πραγματικές τους θέσεις πάνω στον χάρτη της Ελλάδας, εκτός αν ο admin τις έχει ήδη μετακινήσει |
| `V16__greek_name_for_every_list_value.sql` | «Όνομα (GR)» σε κάθε λίστα: σχόλια των δύο στηλών, και τα ελληνικά ονόματα όλων των αρχικών τιμών (μόνο όπου είναι κενά) |
| `V17__company_approval.sql` | η λίστα `APPROVAL_STATUS` (κλειδωμένη) και `approval_id` στο `companies` και στο `recruiter_profiles`· ό,τι υπάρχει ήδη, κι ό,τι γράφεται χωρίς τιμή, είναι εγκεκριμένο. Καταργήθηκαν στο `V23` (§14) |
| `V18__company_profile.sql` | `companies.mission` και `size_id` (λίστα `COMPANY_SIZE`), οι πίνακες `company_sectors` (λίστα `SECTOR`, έως 5) και `company_offices` (λίστα `CITY`)· οι δύο νέες λίστες τις αλλάζει ο admin (§15) |
| `V19__account_changes.sql` | μόνο δεδομένα και σχόλια: `VER_EMAIL_CHANGE` στη λίστα `VERIFICATION_PURPOSE`, `PASSWORD_CHANGE` και `EMAIL_CHANGE` στη λίστα `LOGIN_EVENTS` (§17) |
| `V20__candidate_profile_and_technologies.sql` | οι λίστες `TECH_GROUP`, `TECHNOLOGY`, `SKILL_LEVEL`· `code_list_values.parent_id` (η ομάδα μιας τεχνολογίας)· `user_details.birth_date` και `city_id`· οι πίνακες `user_technologies`, `company_technologies`, `job_posting_technologies` (§19) |
| `V21__technology_level_1_to_10.sql` | το επίπεδο γίνεται βαθμός 1–10 (`user_technologies.level`, `job_posting_technologies.min_level`, με CHECK)· φεύγει η λίστα `SKILL_LEVEL` (Junior → 3, Mid → 6, Senior → 9)· νέα τεχνολογία Oracle APEX (§19) |
| `V22__ai_technologies.sql` | μόνο δεδομένα: η ομάδα `TG_AI` και οι τεχνολογίες Claude, ChatGPT, GitHub Copilot, Cursor, Gemini (§19) |
| `V23__no_approval_and_head_of_hr.sql` | καταργείται η έγκριση: ό,τι περίμενε γίνεται ενεργό, ό,τι είχε απορριφθεί κλείνει (ανενεργός λογαριασμός)· φεύγουν οι στήλες `approval_id` και η λίστα `APPROVAL_STATUS`· νέο `recruiter_profiles.is_hr`, με τον πρώτο recruiter κάθε εταιρείας Head of HR (§14) |
| `V24__salary_rates.sql` | ο υπολογιστής μισθού: οι πίνακες `salary_rate_years` (εισφορές, πλαφόν, πηγή, ενεργό έτος), `salary_tax_brackets` (κλίμακα ανά ηλικία και παιδιά) και `salary_tax_reductions` (μείωση φόρου ανά παιδιά)· το 2026 ως **ανενεργό** πρόχειρο (§20) |
| `V25__job_city_and_experience_level.sql` | η πόλη της αγγελίας γίνεται λίστα (`job_postings.city_id` → `CITY`, το `location` περνά όπου ταιριάζει το όνομα και φεύγει), νέα κλειδωμένη λίστα `EXPERIENCE_LEVEL` και `experience_level_id`, έξι νέες πόλεις, οι triggers ελέγχουν και τις δύο λίστες (§21) |
| `V26__candidate_cv.sql` | το βιογραφικό του λογαριασμού: `cv_file_name`, `cv_size_bytes`, `cv_storage_path` στο `user_details`, με CHECK «όλα ή κανένα» (§22) |
| `V27__user_identities.sql` | ο πίνακας `user_identities`: ποιος λογαριασμός Google / GitHub ανήκει σε ποιον χρήστη (§23) |
| `V28__github_username.sql` | `user_details.github_username`, μόνο το username του GitHub (§24) |
| `V29__username_can_be_the_email.sql` | `user_credentials.username` σε `VARCHAR(150)`, ώστε να χωρά το email ως username (§25) |
| `V30__deleted_accounts.sql` | οι στήλες `cv_*` του `applications` δέχονται NULL, με CHECK «όλα ή κανένα», για τις αιτήσεις ενός διαγραμμένου λογαριασμού· σχόλια στο όνομα του `users` (§26) |
| `V31__accounts_without_password.sql` | το `user_credentials.password_hash` δέχεται NULL: λογαριασμός από Google / GitHub χωρίς κωδικό· οι υπάρχοντες τέτοιοι λογαριασμοί περνούν σε NULL (§27) |
| `db/checks/schema_check.sql` | μόνο ανάγνωση. Βρίσκει πίνακες ή στήλες χωρίς σχόλιο, πίνακες χωρίς audit πεδία ή χωρίς trigger, και στήλες ENUM / CHECK με λίστα κειμένου. Κενό αποτέλεσμα = OK. Το τρέχει το `SchemaCheckTest` σε κάθε build. |

Κανένα `id` δεν αλλάζει. Όλα τα FK των υπαρχόντων δεδομένων μένουν όπως είναι, και τα
migrations μεταφέρουν, δεν σβήνουν.

**Πριν από το πρώτο ξεκίνημα του backend:** `docker compose up -d`. Η εντολή ξαναφτιάχνει το
container της MySQL με το `--log-bin-trust-function-creators=1`, και τα δεδομένα μένουν στο volume.
- Χωρίς τη ρύθμιση, ο χρήστης της εφαρμογής δεν μπορεί να φτιάξει triggers.
- Τότε το Flyway θα περνούσε τα V3–V6 και θα σταματούσε στο V7.
- Το ίδιο χρειάζεται και στον υπολογιστή του σπιτιού.

## 8. API

| endpoint | ποιος | τι κάνει |
| --- | --- | --- |
| `POST /api/auth/register/code` | όλοι | στοιχεία υποψηφίου (username, email, ονοματεπώνυμο, `employmentStatusId`, `jobCategoryIds`: 1 έως 3) και `language` → 202· στέλνει κωδικό στο email (§12) |
| `POST /api/auth/verifications/{verificationId}` | όλοι | `{code}` → token μίας χρήσης |
| `POST /api/auth/register` | όλοι | τα ίδια στοιχεία, `password`, `confirmPassword` και `verificationToken` → 201· γράφει SIGNUP |
| `POST /api/auth/password-reset/code` | όλοι | `{email, language}` → 202 για κάθε email· κωδικός φεύγει μόνο για ενεργό λογαριασμό |
| `POST /api/auth/password-reset` | όλοι | `{verificationToken, password, confirmPassword}` → 204· ακυρώνει τα tokens, γράφει PASSWORD_RESET |
| `POST /api/auth/login` | όλοι | `{username, password}`, όπου username = username ή email → token + χρήστης· γράφει LOGIN_OK / LOGIN_FAIL |
| `POST /api/auth/logout` | συνδεδεμένοι | 204· ακυρώνει τα tokens, γράφει LOGOUT |
| `GET /api/auth/me` | συνδεδεμένοι | ο χρήστης του token |
| `GET /api/code-lists/{code}` | όλοι | οι ενεργές τιμές μιας λίστας `{id, ucode, description}`, με τη σειρά τους |
| `GET /api/code-lists` | ADMIN | όλες οι λίστες `{code, description, editable, values}` (V12) |
| `GET /api/code-lists/{code}/values` | ADMIN | όλες οι τιμές, και οι ανενεργές, με `displayOrder`, `active` και `uses` (πόσες εγγραφές τη χρησιμοποιούν) |
| `POST /api/code-lists/{code}/values` | ADMIN | `{description, descriptionEl?, icon?, mapX?, mapY?}` → 201, στο τέλος της λίστας |
| `PUT /api/code-lists/{code}/values/{id}` | ADMIN | νέο όνομα, ελληνικό όνομα, εικονίδιο, θέση στον χάρτη· το ucode μένει |
| `PUT /api/code-lists/{code}/order` | ADMIN | `{valueIds}`: όλα τα id της λίστας με τη νέα σειρά |
| `PUT /api/code-lists/{code}/values/{id}/deactivate` · `/activate` | ADMIN | ανενεργή / ενεργή |
| `DELETE /api/code-lists/{code}/values/{id}` | ADMIN | 204, μόνο αν καμία εγγραφή δεν τη χρησιμοποιεί |
| `POST /api/users/recruiters` | ADMIN | νέος recruiter, πλέον και με username |

Νέοι κωδικοί σφάλματος:
- `UsernameAlreadyExists` (409);
- `EmploymentStatusInvalidArgument` / `JobCategoryInvalidArgument` (400), για τιμή εκτός λίστας ή ανενεργή·
- `TOKEN_REVOKED` (401)·
- οι πέντε `VERIFICATION_*` του κωδικού στο email (§12)·
- των λιστών (V12, 409 εκτός αν γράφεται αλλιώς): `CodeListInvalidState` (λίστα με enum),
  `CodeListValueInvalidState` (τιμή σε χρήση), `CodeListLastValueInvalidState` (η τελευταία ενεργή),
  `CodeListValueAlreadyExists` (ίδιο όνομα στη λίστα), `CodeListOrderInvalidArgument` (400: η σειρά
  δεν έχει όλα τα id), `CodeListNotFound` / `CodeListValueNotFound` (404).

Το `INVALID_CREDENTIALS` λέει πλέον «Wrong username or password, or the account is temporarily locked.».

## 9. Frontend

- **Login:** ένα πεδίο «Όνομα χρήστη ή email».
- **Εγγραφή** σε δύο βήματα (§12):
  - στοιχεία: username, email, ονοματεπώνυμο, και εργασιακή κατάσταση και ειδικότητα σε dropdowns από το `/api/code-lists`·
  - ο κωδικός του email σε popup, και μετά κωδικός πρόσβασης με επιβεβαίωση·
  - στο τέλος, η οθόνη login με μήνυμα και το username ήδη γραμμένο.
  - Τα λάθη του server (`UsernameAlreadyExists`, `…InvalidArgument`) κοκκινίζουν το πεδίο τους.
- **«Ξέχασες τον κωδικό;»** στο login: email → κωδικός σε popup → νέος κωδικός με επιβεβαίωση → login.
- **Admin:** στήλη username στη λίστα χρηστών και πεδίο username στη φόρμα νέου recruiter.
- **Logout:** καλεί τον server και καθαρίζει το session (§4.17).
- **i18n:** EL / EN για όλα τα νέα κείμενα, και `codeList.EMP_*` για τις τιμές εργασιακής κατάστασης.
- Ο κανόνας του username ζει στο `shared/username.ts`, ίδιος με το `UsernameRule` του backend.
- **Φόρτωση, στο διαστημικό ύφος** (14/12):
  - **Ραντάρ** (`app-loader`): σε κάθε σελίδα που περιμένει τον server, με «Ψάχνουμε θέσεις…» στις αγγελίες.
  - **Σκελετός με αστερόσκονη** (`app-loader kind="skeleton"`): στις λίστες (οι αιτήσεις μου, οι recruiters,
    οι χρήστες του admin), στη θέση των γραμμών που έρχονται.
  - **Κομήτης** (`[gxBusy]`, `shared/busy.ts`): στο κάτω μέρος του κουμπιού που περιμένει, με `aria-busy`.
  - **Πύραυλος** (`app-rocket-launch`): μόλις ο server δεχτεί μια αίτηση, πετά ~2,8″ και μετά πάμε στην
    αρχική· «Συνέχεια», κλικ ή Escape τον παρακάμπτουν. Αν η αίτηση αποτύχει, μένει η φόρμα με το λάθος.
  - Με «λιγότερη κίνηση» στο σύστημα (`prefers-reduced-motion`) τίποτα δεν κινείται: το ραντάρ μένει ακίνητο,
    και ο πύραυλος δείχνει μόνο το μήνυμα.

## 10. Tests

| test | τι δείχνει |
| --- | --- |
| `SchemaCheckTest` | μια βάση στο V2 με δεδομένα (`db/sample_v2_data.sql`: ελληνικό email, διπλά usernames, ανενεργός χρήστης, ελληνική κατηγορία) περνά στο V8 χωρίς απώλειες· το `schema_check.sql` είναι κενό· ένας «σπασμένος» πίνακας πιάνεται· οι triggers σφραγίζουν εγγραφή απ' έξω με 0 και αρνούνται τιμή άλλης λίστας |
| `IdentityFlowIntegrationTest` | από HTTP ως τη MySQL. Καλύπτει: signup (4 πίνακες + SIGNUP με IP και browser, όλα με created_by 0, hash BCrypt)· ίδιο email ή username με άλλα κεφαλαία → 409· τιμή άλλης λίστας → 400· λάθος κωδικό και άγνωστο χρήστη (ίδια απάντηση, LOGIN_FAIL)· κλείδωμα μετά από 5 αποτυχίες· ανενεργό λογαριασμό· claims του token· logout με TOKEN_REVOKED και audit από τον ίδιο τον χρήστη· ανοιχτές λίστες |
| `CodeListAdminIntegrationTest` | οι λίστες του admin από το HTTP ως τη MySQL (V12): μόνο οι λίστες χωρίς enum αλλάζουν· νέα τιμή στο τέλος, με ucode από το όνομα (και από ελληνικό, με λατινικά)· ίδιο όνομα → 409· μετονομασία που κρατά το ucode· σειρά μόνο με όλα τα id· τιμή σε χρήση (εταιρεία με την πόλη) → μόνο απενεργοποίηση, αχρησιμοποίητη → διαγραφή· η τελευταία ενεργή μένει |
| unit / web slice | `UserServiceTest`, `AuthRestControllerTest`, `SecurityRulesTest` (logout, παλιό και νέο token, ανοιχτές λίστες), `JwtServiceTest` (claims) |
| κωδικός email (§12) | `VerificationServiceTest` (όρια, λήξη, μπλοκάρισμα, token μίας χρήσης, με σταθερό ρολόι)· `VerificationMailerTest` (θέμα και κείμενο ανά γλώσσα, αποτυχία SMTP χωρίς exception)· στο `IdentityFlowIntegrationTest` οι δύο ροές από το HTTP ως τη MySQL, με «γραμματοκιβώτιο» στη θέση του SMTP |
| frontend | `verification-dialog` (μόνο ψηφία, λάθος κωδικός, αντίστροφη μέτρηση και νέος κωδικός, Esc), `email-verification` (ίδιος κωδικός όταν ξανανοίγει, νέος για άλλο email), `register` (δύο βήματα, token που μένει, λήξη), `forgot-password`, `password` (`passwordsMatch`)· `auth.service` (logout στον server και τοπικά), `auth.interceptor` (TOKEN_REVOKED, 401 στο ίδιο το logout), `login`, `register` (λίστες, μεταφράσεις, λάθη ανά πεδίο), `admin` (username) |

09/12/2026, μετά τον κωδικό στο email: **backend 225 / 225**, **frontend 116 / 116**, `ng build` καθαρό.

**Postman:**
- Ο φάκελος 1 στέλνει username στο login και στον recruiter.
- Ο 2 κάνει την εγγραφή σε τρία αιτήματα, με τον κωδικό διαβασμένο από το Mailpit, λάθος κωδικό, διπλό username και token που ξαναχρησιμοποιείται· μετά login με username και με email, και άγνωστο χρήστη.
- Ο 6: logout και παλιό token.
- Ο 7: «Ξέχασες τον κωδικό;», με άγνωστο email, νέο κωδικό, και login με τον παλιό και με τον νέο.
- **Ελέγχθηκε 09/12: 48 / 48** πάνω στο backend και στο Mailpit, με αντίγραφο του `collection.py verify` σε Node (στο laptop δεν υπάρχει Python).

## 11. Τι μένει για μετά

- ~~**Login με Google / Apple / GitHub**~~: έγινε 14/12 για Google και GitHub, με τον πίνακα
  `user_identities` (§23). Το Apple έμεινε έξω.
- **Οθόνη ιστορικού** του `user_log` για τον admin, και ξεκλείδωμα / `ACC_LOCKED` από την οθόνη.
- **Αλλαγή κωδικού** από τον συνδεδεμένο χρήστη, με το `tokens_valid_after` να βγάζει τις άλλες συσκευές. Το «Ξέχασες τον κωδικό;» υπάρχει ήδη (§12).
- **Καθάρισμα του `verification_codes`:** οι γραμμές μένουν για ιστορικό. Μια προγραμματισμένη εργασία θα μπορούσε να σβήνει όσες είναι πάνω από, π.χ., 30 ημέρες.

## 12. Κωδικός επιβεβαίωσης στο email

*Προστέθηκε 09/12/2026, με αίτημα του χρήστη.* Η εγγραφή υποψηφίου και το «Ξέχασες τον κωδικό;»
περνούν πλέον από έναν 5ψήφιο κωδικό που φτάνει στο email. Έτσι αποδεικνύεται ότι το email ανήκει
σε αυτόν που το γράφει.

**Η ροή, ίδια και στις δύο περιπτώσεις:**
1. Τα στοιχεία (εγγραφή) ή το email (reset) πάνε στο `…/code` → 202 με `verificationId`, λήξη και
   αναμονή για νέο κωδικό. Το backend γράφει γραμμή στο `verification_codes` και στέλνει το email.
2. Ο χρήστης γράφει τον κωδικό σε popup → `POST /api/auth/verifications/{verificationId}` → token
   μίας χρήσης.
   Το email της εγγραφής ξεκινά με τον τίτλο «Ένα βήμα πριν την εκτόξευση» (11/12): πρώτη γραμμή
   στο HTML, στο απλό κείμενο και στην προεπισκόπηση του inbox. UTF-8 παντού.
3. Οθόνη κωδικού πρόσβασης, με επιβεβαίωση. Μαζί με το token δίνει εγγραφή (201) ή νέο κωδικό (204).
   Μετά, η οθόνη login με μήνυμα και το username / email ήδη γραμμένο.

**Οι αποφάσεις του χρήστη (09/12):**
- Τα email πάνε στο **Mailpit στο Docker** όσο αναπτύσσουμε. Για πραγματικό SMTP αλλάζουν μόνο τα
  `MAIL_*` του `.env`.
- Ο λογαριασμός γράφεται στη βάση **μόνο στο 3ο βήμα**. Ως τότε δεν υπάρχει γραμμή στο `users`, άρα
  ούτε μισοτελειωμένοι λογαριασμοί που πιάνουν username και email.
- Ο κωδικός πρόσβασης κρατά τον κανόνα που υπάρχει (`PasswordRule`): 8+ χαρακτήρες, με πεζό,
  κεφαλαίο, ψηφίο και ένα από τα `!@#$%^&+=`.
- Νέος πίνακας `verification_codes`, με BCrypt hash του κωδικού.

**Οι κανόνες, και γιατί:**

| κανόνας | γιατί |
| --- | --- |
| ο κωδικός αποθηκεύεται μόνο ως BCrypt, το token μόνο ως SHA-256 | όποιος διαβάζει τη βάση δεν μπορεί να ολοκληρώσει εγγραφή ή reset για ξένο email. Ο κωδικός έχει μόνο 90.000 τιμές και θέλει αργό hash· το token είναι 32 τυχαία bytes και αρκεί γρήγορο |
| ισχύει 10 λεπτά· 5 λάθη τον μπλοκάρουν | με 5 προσπάθειες σε 90.000 τιμές, η πιθανότητα να τον μαντέψει κανείς είναι 1 στις 18.000 |
| νέος κωδικός μετά από 60″, το πολύ 5 την ώρα ανά email και σκοπό (429) | να μη γίνει το backend εργαλείο για spam σε ξένα email |
| ο νέος κωδικός ακυρώνει τους παλιούς του ίδιου email και σκοπού | ισχύει μόνο ο τελευταίος που έφτασε |
| το token: μία χρήση, 15 λεπτά· στην εγγραφή, δεμένο στο email του κωδικού | ένα token δεν φτιάχνει λογαριασμό με άλλο email |
| reset: η ίδια απάντηση 202 για κάθε email | η απάντηση δεν προδίδει ποια email έχουν λογαριασμό. Γράφεται γραμμή και για άγνωστο ή ανενεργό email, χωρίς να φύγει email, ώστε να ισχύουν τα ίδια όρια |
| το email φεύγει μετά το commit, σε άλλο νήμα (`@Async` + `@TransactionalEventListener`) | ο χρόνος απάντησης δεν δείχνει αν στάλθηκε email. Ένας αργός SMTP δεν κρατά ανοιχτή τη συναλλαγή, και αν η συναλλαγή γυρίσει πίσω δεν φεύγει κωδικός που δεν υπάρχει |
| το token καταναλώνεται μέσα στη συναλλαγή της εγγραφής ή του reset | αν η εγγραφή αποτύχει (π.χ. username που πιάστηκε στο μεταξύ), το token μένει έγκυρο και ο χρήστης δεν ζητά νέο κωδικό |
| ο νέος κωδικός πρόσβασης ακυρώνει όλα τα παλιά tokens και ξεκλειδώνει τον λογαριασμό | όποιος κρατούσε ένα session το χάνει. Γράφεται `PASSWORD_RESET` στο `user_log` |
| στα logs: μόνο uuid, σκοπός και αν στάλθηκε email | ποτέ ο κωδικός ή το email |

**Κωδικοί σφάλματος** (`VerificationException`):

| κωδικός | HTTP | πότε |
| --- | --- | --- |
| `VERIFICATION_CODE_INVALID` | 400 | λάθος κωδικός |
| `VERIFICATION_BLOCKED` | 400 | 5 λάθη στον ίδιο κωδικό |
| `VERIFICATION_EXPIRED` | 400 | ο κωδικός έληξε, αντικαταστάθηκε από νεότερο ή επιβεβαιώθηκε ήδη |
| `VERIFICATION_TOKEN_INVALID` | 400 | το token χρησιμοποιήθηκε, έληξε ή είναι άλλου email |
| `VERIFICATION_TOO_MANY_REQUESTS` | 429 | νέος κωδικός πριν από τα 60″ ή πάνω από 5 την ώρα |

**Ο πίνακας `verification_codes`** (`V9`). Μία γραμμή = ένας κωδικός που στάλθηκε.

| στήλη | τύπος | σχόλιο |
| --- | --- | --- |
| uuid | BINARY(16) UNIQUE | Ο δημόσιος κωδικός του αιτήματος· ο browser τον στέλνει πίσω με τον κωδικό |
| purpose_id | BIGINT FK | List: VERIFICATION_PURPOSE |
| email | VARCHAR(150) | Σε πεζά |
| user_id | BIGINT FK, κενό | Ο λογαριασμός του reset· κενό στην εγγραφή και σε άγνωστο email |
| code_hash | VARCHAR(100) | BCrypt του κωδικού |
| expires_at | DATETIME(6) | 10 λεπτά μετά την αποστολή· νεότερος κωδικός το φέρνει στο τώρα |
| attempts | INT | Λάθος κωδικοί· στους 5 μπλοκάρει |
| verified_at | DATETIME(6), κενό | Πότε γράφτηκε ο σωστός κωδικός |
| token_hash | CHAR(64) UNIQUE, κενό | SHA-256 του token μίας χρήσης |
| used_at | DATETIME(6), κενό | Πότε ολοκληρώθηκε το 3ο βήμα· μετά η γραμμή δεν ξαναχρησιμοποιείται |
| ip, user_agent | VARCHAR | Από πού ζητήθηκε ο κωδικός |

Index (`email`, `purpose_id`, `created`) για τα όρια, και triggers `bi_` / `bu_` όπως στο V7.

**Frontend:**
- `components/verification-dialog`:
  - το popup (CDK Dialog) με ένα πεδίο. Κρατά μόνο ψηφία, άρα δουλεύει και μια επικόλληση «48 213».
    Έχει αντίστροφη μέτρηση για νέο κωδικό, και κλείνει με Άκυρο ή Esc.
  - `EmailVerification`: στέλνει τον κωδικό και ανοίγει το popup. Αν ο χρήστης το κλείσει και
    ξαναπατήσει «Συνέχεια» για το ίδιο email, ανοίγει πάλι τον ίδιο κωδικό. Αλλιώς θα έπεφτε στο
    όριο των 60″.
- `components/new-password-fields`: κωδικός και επιβεβαίωση, κοινά για εγγραφή και reset, με τον
  έλεγχο `passwordsMatch` του `shared/password.ts`.
- Εγγραφή σε δύο βήματα («Βήμα 1 από 2»). Με το «Αλλαγή στοιχείων» το token μένει, όσο δεν αλλάζει
  το email.
- Νέα σελίδα `/forgot-password`, με σύνδεσμο από το login.
- Μετά: `/login?registered=1` ή `?reset=1`. Το username περνά στο state της πλοήγησης, όχι στο URL.

**Mailpit:**
- Το `docker compose up -d` το σηκώνει μαζί με τη MySQL (container `galaxis-mailpit`).
- Τα email: http://localhost:8025. Το backend στέλνει στο SMTP του, στη θύρα 1025.
- Για πραγματικά email, π.χ. Gmail με app password στην παρουσίαση, στο `.env` αλλάζουν τα
  `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_SMTP_AUTH`, `MAIL_STARTTLS` και
  `MAIL_FROM`. Υπάρχει παράδειγμα στο `.env.example`.

**Έλεγχος 09/12:**
- Οι δύο ροές πέρασαν στον browser, με πραγματικό email στο Mailpit:
  - λάθος και σωστός κωδικός· κωδικοί που διαφέρουν· αδύναμος κωδικός·
  - login με τον νέο κωδικό· άγνωστο email χωρίς email στο Mailpit· Esc.
- Και στα δύο θέματα, το popup και οι σελίδες έχουν αντίθεση τουλάχιστον 5,5:1.

## 13. Μόνιμοι λογαριασμοί της ανάπτυξης

*Προστέθηκε 09/12/2026, με αίτημα του χρήστη.* Κάθε νέα βάση έχει αμέσως τρεις λογαριασμούς, όλους
με κωδικό `Admin12345!`:

| username | email | ρόλος | προφίλ |
| --- | --- | --- | --- |
| `admin` | admin@galaxis.local | ADMIN | — |
| `basiliskm` | basiliskm@example.com | CANDIDATE | Full-time, Full Stack |
| `stef` | stef@example.com | CANDIDATE | Full-time, Full Stack |

- Τους φτιάχνει το `StandingUsers` στην εκκίνηση, πριν από το `AdminBootstrap`, και μόνο όσους
  λείπουν. Ένας λογαριασμός με ίδιο username ή email, ή ένας άλλος admin, δεν αλλάζει ποτέ.
- **Απόφαση χρήστη: στον κώδικα, όχι στο `.env`**, ώστε να ισχύουν σε κάθε υπολογιστή χωρίς
  ρύθμιση. Το τίμημα: ο κωδικός είναι δημόσιος. Γι' αυτό σε πραγματική εγκατάσταση κλείνουν με
  `STANDING_USERS=false`, και ο admin έρχεται από το `.env`.
- Δεν είναι Flyway migration: ένα migration τρέχει σε κάθε βάση και δεν κλείνει με μια ρύθμιση.
- Δεν γράφεται `SIGNUP` στο `user_log`, γιατί δεν τους έγραψε άνθρωπος. Τους υπογράφει ο system (0).
- Tests: `StandingUsersTest` (κανένας υπάρχων λογαριασμός δεν αλλάζει, κλειστό = τίποτα, ο κωδικός
  τηρεί το `PasswordRule`) και στο `IdentityFlowIntegrationTest` login και των τριών σε πραγματική MySQL.
- Έλεγχος 09/12: **backend 231 / 231**, Postman 48 / 48 με τον μόνιμο admin. Στη βάση του laptop ο `stef`
  φτιάχτηκε στην εκκίνηση, ενώ ο `basiliskm` υπήρχε ήδη (λογαριασμός του χρήστη) και δεν άλλαξε.

## 14. Εγγραφή εργοδότη και Head of HR

**Από 11/12 (απόφαση χρήστη, `V23`) δεν υπάρχει έγκριση από τον admin.** Ό,τι γράφεται είναι ενεργό αμέσως:
- Ο εργοδότης γράφει την εταιρεία του **μία φορά** και γίνεται ο **Head of HR** της
  (`recruiter_profiles.is_hr = 1`). Δημοσιεύει αγγελίες αμέσως.
- **Ίδιο ΑΦΜ** με υπάρχουσα εταιρεία, ή το όνομα μιας παλιάς εταιρείας χωρίς ΑΦΜ → η εγγραφή σταματά με
  `RegisteredCompanyAlreadyExists` (409): ο νέος recruiter ζητά λογαριασμό από τον Head of HR.
  Όνομα που ανήκει σε εταιρεία με άλλο ΑΦΜ → `CompanyAlreadyExists`, όπως πριν.
- Ο **Head of HR** (και ο admin) φτιάχνει recruiters της εταιρείας του με αρχικό κωδικό
  (`POST /api/companies/{id}/recruiters`) και δίνει ή παίρνει το Head of HR
  (`PUT` / `DELETE /api/companies/{id}/recruiters/{uuid}/hr`). Αλλιώς `HeadOfHrNotAuthorized` (403).
- Κάθε εταιρεία κρατά **τουλάχιστον έναν ενεργό Head of HR**: ούτε αφαίρεση του δικαιώματος ούτε
  απενεργοποίηση του λογαριασμού από τον admin περνά, αν θα έμενε χωρίς (`HeadOfHrInvalidArgument`, 400).
- Ο admin φτιάχνει ακόμη recruiters από την καρτέλα «Νέος recruiter»· ο πρώτος μιας εταιρείας χωρίς
  recruiters γίνεται Head of HR.
- **Οι recruiters μιας εταιρείας** (όνομα, email, ημερομηνία εγγραφής, Head of HR, ενεργός):
  `GET /api/companies/{id}/recruiters`, μόνο για τους recruiters της ίδιας εταιρείας και τον admin
  (`RecruitersNotAuthorized`). Φαίνονται στη σελίδα της εταιρείας· το `manageRecruiters` του προφίλ
  λέει αν ο θεατής είναι admin ή Head of HR. Το `/api/auth/me` δίνει `company.hr`.
- Η μετάβαση (`V23`): στη βάση του laptop όλες οι εταιρείες και οι εργοδότες ήταν ήδη εγκεκριμένοι· ο
  πρώτος recruiter (μικρότερο id) κάθε εταιρείας έγινε Head of HR.

*Ιστορικό — η έγκριση όπως ίσχυε 10/12 έως 11/12 (`V17`):*

Αποφάσεις του χρήστη (10/12):
- Ο εργοδότης γράφεται μόνος του από την «Εγγραφή», με τον ίδιο κωδικό στο email, και δίνει
  εταιρεία, ΑΦΜ (9 ψηφία με ψηφίο ελέγχου), πόλη από τη λίστα `CITY` και ιστότοπο.
- **Νέα εταιρεία** → `APPR_PENDING`. Ο εργοδότης συνδέεται, αλλά δεν γράφει ούτε δημοσιεύει
  αγγελίες μέχρι να την εγκρίνει ο admin.
- **Ίδιο ΑΦΜ** με υπάρχουσα εταιρεία → αίτημα ένταξης (`recruiter_profiles.approval_id = APPR_PENDING`),
  που το εγκρίνει κι αυτό ο admin. Μια παλιά εταιρεία χωρίς ΑΦΜ βρίσκεται με το όνομα.
- Όνομα που ανήκει σε εταιρεία με άλλο ΑΦΜ → `CompanyAlreadyExists`· ΑΦΜ απορριφθείσας εταιρείας → `VatNumberInvalidArgument`.
- Δημοσιεύει όποιος έχει εγκεκριμένη και την ένταξη και την εταιρεία (`RecruiterProfile.canPublish`).
  Αλλιώς `CompanyInvalidState` ή `RecruiterProfileInvalidState`. Ο κατάλογος εταιρειών δείχνει μόνο τις εγκεκριμένες.
- Μια απόφαση παίρνεται μία φορά (`ApprovalInvalidState`).

API: `POST /api/auth/register/employer/code`, `POST /api/auth/register/employer`,
`GET /api/approvals`, `PUT /api/approvals/companies/{id}/approve|reject`,
`PUT /api/approvals/members/{uuid}/approve|reject` (μόνο admin). Το `/api/auth/me` δίνει και `company`
με τις δύο εγκρίσεις.

Frontend: επιλογή «Υποψήφιος / Εργοδότης» στην εγγραφή, ειδοποίηση στις «Αγγελίες» όσο περιμένει,
καρτέλα «Εγκρίσεις» στη διαχείριση με τον αριθμό των αιτημάτων.

Tests (από 11/12): `EmployerSignupIntegrationTest` (νέα εταιρεία ενεργή με Head of HR, ίδιο ΑΦΜ → ο Head of HR
φτιάχνει τον λογαριασμό, ο τελευταίος Head of HR μένει, παλιά εταιρεία με όνομα, ο πρώτος recruiter του
admin, λάθος ΑΦΜ και πόλη), το `company-recruiters.spec` και ο φάκελος «9. Employer sign-up» του Postman.

## 15. Σελίδα και προφίλ εταιρείας

Αποφάσεις του χρήστη (10/12): περιγραφή και αποστολή, μέγεθος (λίστα), τομείς (λίστα, πολλαπλή
επιλογή) και γραφεία σε πολλές πόλεις, ώστε ο χάρτης της αρχικής να φιλτράρει και τους πλανήτες.

- **Πίνακες (`V18`):** `companies.mission`, `companies.size_id` → `COMPANY_SIZE`, `company_sectors`
  (1 γραμμή ανά τομέα, έως 5, ο trigger αρνείται τον έκτο) και `company_offices` (1 γραμμή ανά πόλη).
  Η έδρα μένει στο `companies.city_id` και δεν γράφεται ξανά στα γραφεία.
- **Λίστες:** `COMPANY_SIZE` (5 τιμές) και `SECTOR` (12 τιμές), με «Όνομα (ENG)» και «Όνομα (GR)»,
  από την καρτέλα «Λίστες» του admin. Μια τιμή που έγινε ανενεργή μένει στις εταιρείες που την έχουν.
- **Ποιος βλέπει:** η σελίδα μιας εγκεκριμένης εταιρείας είναι δημόσια· μιας εταιρείας σε αναμονή,
  μόνο τα μέλη της και ο admin (αλλιώς 404).
- **Ποιος αλλάζει:** οι εργοδότες με εγκεκριμένη ένταξη (ακόμη κι αν η εταιρεία περιμένει) και ο admin.
  Το ΑΦΜ που υπάρχει το αλλάζει μόνο ο admin (`VatNumberInvalidArgument`)· ο εργοδότης το συμπληρώνει
  μόνο αν λείπει. Ίδιο όνομα ή ΑΦΜ με άλλη εταιρεία → `CompanyAlreadyExists` / `VatNumberAlreadyExists`.
- **Νέα εταιρεία από τον admin:** το ΑΦΜ είναι πλέον υποχρεωτικό (οι παλιές μένουν χωρίς).
- **API:** `GET /api/companies/{id}` (με τις ανοιχτές θέσεις), `PUT /api/companies/{id}`· το
  `GET /api/companies` δίνει και `cityIds` (έδρα και γραφεία) για τον χάρτη.
- **Frontend:** `/companies/:id` (σελίδα) και `/companies/:id/edit` (επεξεργασία, τομείς και γραφεία σε
  κάρτες), «Η εταιρεία μου» στο navbar του εργοδότη, «Σελίδα εταιρείας» στο επίκεντρο της αρχικής.
- **Tests:** τέσσερα νέα στο `EmployerSignupIntegrationTest`, `company.spec.ts`, `company-form.spec.ts`,
  και ο φάκελος «10. Company page» της συλλογής Postman.

## 16. Εικόνες: avatar και λογότυπο

- **Στήλες:** `user_details.avatar_path` και `companies.logo_path`, από το `V11`· χωρίς νέο migration.
- **Αρχεία:** στον δίσκο, στο `uploads/images/`, με τυχαίο όνομα (`<uuid>.png|jpg|webp`), όπως τα
  βιογραφικά. PNG, JPEG ή WebP, έως 2 MB· ο τύπος κρίνεται από τα πρώτα bytes, όχι από το όνομα.
- **Αλλαγή:** η νέα εικόνα γράφεται πρώτα· η παλιά σβήνεται μόνο αν περάσει το commit, και η νέα
  σβήνεται αν δεν περάσει (`UploadedFiles`, που κάνει το ίδιο και για το βιογραφικό του λογαριασμού, §22).
- **API:** `PUT` / `DELETE /api/account/avatar` (ο ίδιος ο χρήστης), `PUT` / `DELETE
  /api/companies/{id}/logo` (όσοι αλλάζουν την εταιρεία, §15), `GET /api/images/{name}` (δημόσιο,
  με cache ενός έτους, αφού κάθε ανέβασμα παίρνει νέο όνομα). Το DTO δίνει μόνο το όνομα
  (`avatar`, `logo`).
- **Λάθη:** `AvatarInvalidArgument`, `LogoInvalidArgument` (400).
- **Frontend:** το component `image-upload` (ανεβαίνει μόλις διαλεχτεί η εικόνα· ο browser κόβει
  ήδη άλλους τύπους και αρχεία πάνω από 2 MB). Ο πλανήτης δείχνει το λογότυπο της εταιρείας·
  αλλιώς, όπως πριν, το favicon του ιστότοπού της.
- **Αστροναύτες:** 12 έτοιμα avatar σε SVG (`shared/avatars.ts`). Από τις 14/12 (§25) κάθε ρόλος
  ανεβάζει φωτογραφία, και ο αστροναύτης φαίνεται **μόνο όσο δεν υπάρχει**: ένας από το uuid του
  λογαριασμού (`defaultAvatar`), τυχαίος αλλά πάντα ο ίδιος, χωρίς στήλη στη βάση. Κανείς δεν τον
  διαλέγει και δεν ανεβαίνει ως αρχείο.

## 17. Ο λογαριασμός μου

- **Μενού:** στο navbar, μόνο η φωτογραφία (ή ο αστροναύτης) και ένα βελάκι· το όνομα ακούγεται στους
  αναγνώστες οθόνης. Το μενού γράφει πάνω-πάνω όνομα και ρόλο, και μετά «Ο λογαριασμός μου» και
  «Αποσύνδεση» (Escape ή κλικ έξω το κλείνουν).
- **Χωρίς JavaScript του Bootstrap:** τα μενού είναι δικά μας components, και το
  `bootstrap.bundle` έβγαζε σφάλμα στο Escape / στα βελάκια, γιατί έψαχνε δικό του dropdown.
  Από το `angular.json` μένει μόνο το CSS του Bootstrap.
- **Σελίδα `/account`:** φωτογραφία (§16)· όνομα και επώνυμο· για τον υποψήφιο και εργασιακή
  κατάσταση και έως 3 ειδικότητες, όλα προαιρετικά (§25). Το username δεν αλλάζει, εκτός αν είναι το
  ίδιο το email (§25).
- **Κωδικός πρόσβασης:** χρειάζεται τον τωρινό (`CurrentPasswordInvalidArgument` αλλιώς). Οι άλλες
  συσκευές αποσυνδέονται (`tokens_valid_after`), και η σελίδα παίρνει νέο token στην απάντηση.
- **Email:** ο κωδικός πηγαίνει στο **νέο** email (σκοπός `EMAIL_CHANGE`), με το ίδιο popup και τα
  ίδια όρια με την εγγραφή. Email άλλου λογαριασμού → `EmailAlreadyExists`. Το token του κωδικού
  περνά μόνο για τον χρήστη που τον ζήτησε, μία φορά.
- **Ιστορικό:** το `user_log` γράφει `PASSWORD_CHANGE` και `EMAIL_CHANGE`.
- **API:** `PUT /api/account`, `PUT /api/account/password`, `POST /api/account/email/code`, και μετά
  `POST /api/auth/verifications/{id}` και `PUT /api/account/email`.

## 18. Η οθόνη του admin

- **Λογαριασμοί:** αναζήτηση στο όνομα, το username ή το email (`GET /api/users?q=`), μαζί με το
  φίλτρο ρόλου. Η στήλη «Εταιρεία» δείχνει την εταιρεία κάθε recruiter, με σύνδεσμο στη σελίδα της και
  ένδειξη Head of HR. Οι ενέργειες είναι εικονίδια, με το όνομά τους στο hover: δικαίωμα admin (δίνω /
  αφαιρώ) και ενεργοποίηση / απενεργοποίηση.
- **Δικαίωμα admin:** `PUT` / `DELETE /api/users/{uuid}/admin`. Ο τύπος του χρήστη μένει ίδιος.
  Κανείς δεν αλλάζει το δικό του δικαίωμα, ώστε να μένει πάντα ένας admin· ο admin
  χωρίς τύπο (ο μόνιμος `admin`) δεν το χάνει. Και τα δύο → `AdminInvalidArgument`.
- **Λίστες:** μια λίστα με ομάδες (π.χ. `TECHNOLOGY` → `TECH_GROUP`) έχει στο μενού ένα υπομενού
  ανά ομάδα, όπως είναι στη βάση· μια νέα ομάδα φαίνεται μόνη της. Η ομάδα δείχνει μόνο τις τιμές της,
  η νέα τιμή παίρνει αυτή την ομάδα, και η σειρά αλλάζει ανάμεσα στις τιμές της ίδιας ομάδας.
- **Πότε ισχύει:** αμέσως, γιατί οι ρόλοι διαβάζονται από τη βάση σε κάθε αίτημα, όχι από το
  token. Η μπάρα του χρήστη ενημερώνεται στο επόμενο login.

## 19. Τεχνολογίες, ημερομηνία γέννησης και πόλη

Αίτημα χρήστη 11/12: ο υποψήφιος λέει πού μένει και τι ξέρει, και ο εργοδότης τι δουλεύει και τι
ζητά, ώστε η αναζήτηση να φέρνει πιο ταιριαστές αγγελίες.

- **Υποψήφιος:** ημερομηνία γέννησης (18 έως 100 ετών), πόλη (λίστα `CITY`) και 1 έως 20
  τεχνολογίες, η καθεμία με βαθμό από 1 έως 10 (slider). Από τις 14/12 είναι προαιρετικά (§25)·
  μια τεχνολογία που διαλέγεται θέλει πάντα βαθμό.
  Η ηλικία ελέγχεται μόνο όταν αλλάζει η ημερομηνία, ώστε μια σωστή ημερομηνία να μη γίνεται λάθος με τα χρόνια.
- **Εταιρεία:** έως 30 τεχνολογίες, χωρίς επίπεδο. Φαίνονται στη σελίδα της.
- **Αγγελία:** έως 10 τεχνολογίες, με προαιρετικό **ελάχιστο** βαθμό 1–10 (κενό = οποιοσδήποτε).
- **Βαθμός 1–10, όχι λίστα** (απόφαση χρήστη 11/12, `V21`): στο `V20` ήταν η λίστα `SKILL_LEVEL`
  (junior, mid, senior). Ο αριθμός συγκρίνεται κατευθείαν, και το εύρος το φυλά ένα CHECK στη βάση
  και το `TechnologySkill` στην εφαρμογή. Τα υπάρχοντα πέρασαν ως 3, 6 και 9.
- **Αναζήτηση:** `GET /api/jobs?technologyId=…`, επαναλαμβανόμενο. Μια αγγελία ταιριάζει αν
  ζητά **έστω μία** από τις τεχνολογίες. Ο υποψήφιος γεμίζει το φίλτρο με τις δικές του μ' ένα κουμπί.
- **Ταίριασμα:** στη λίστα και στη σελίδα της αγγελίας ο υποψήφιος βλέπει με πράσινο όσες
  ξέρει στον βαθμό που ζητά ή ψηλότερα. Ο εργοδότης βλέπει το ίδιο στην αίτηση, μαζί με την πόλη
  του υποψηφίου. Ο κανόνας ζει σε ένα σημείο σε κάθε πλευρά: `TechnologySkill.atLeast` και `matchingIds`.
- **Ομάδες:** κάθε τεχνολογία ανήκει σε μια τιμή του `TECH_GROUP` μέσω του `parent_id`. Ο κανόνας
  ζει στο `CodeLists.GROUP_LISTS` και στους triggers του `code_list_values`: μόνο οι τεχνολογίες
  έχουν ομάδα, και πάντα από αυτή τη λίστα. Ο admin διαλέγει την ομάδα στην καρτέλα «Λίστες»
  (`groupId`, αλλιώς `GroupInvalidArgument`), και η οθόνη δείχνει τις τεχνολογίες ομαδοποιημένες.
- **AI** (αίτημα χρήστη 11/12, `V22`): η ομάδα `TG_AI` με Claude, ChatGPT, GitHub Copilot, Cursor και
  Gemini, με τον ίδιο βαθμό 1–10. Είναι κανονικές τιμές της `TECHNOLOGY`, άρα τις αλλάζει ο admin.
- **Η εγγραφή** (11/12): οι ενότητες έχουν τίτλο (Λογαριασμός, Εταιρεία, Τα στοιχεία σου, Ειδικότητες &
  τεχνολογίες). Κάθε γραμμή τεχνολογίας είναι πλέγμα «όνομα · slider · βαθμός · ×», ώστε το × να είναι
  δεξιά και στοιχισμένο σε όλες· στο κινητό ο slider πάει σε δική του σειρά.
- **Λίστες:** τις `TECHNOLOGY` και `TECH_GROUP` τις αλλάζει ο admin. Μια τεχνολογία που
  απενεργοποιήθηκε μένει σε όποιον την έχει ήδη.
- **Λάθη:** `BirthDateInvalidArgument`, `TechnologyInvalidArgument`, `SkillLevelInvalidArgument`
  (κενός βαθμός ή εκτός 1–10), `GroupInvalidArgument` (400).
- **Frontend:** τα components `technology-picker` (αναζήτηση, chips ανά ομάδα, slider 1–10 ανά
  τεχνολογία· στην αγγελία το 0 σημαίνει «οποιοσδήποτε») και `technology-badges` («Java · 6/10», στην αγγελία «6+»), που χρησιμοποιούνται στην εγγραφή, στον λογαριασμό, στην εταιρεία,
  στην αγγελία, στον κατάλογο και στην αίτηση.
- **Μόνιμοι υποψήφιοι** (§13): σε νέα βάση παίρνουν 01/01/1990, Αθήνα, Java (6) και Vue.js (3).
- **Ημερομηνίες ηη/μμ/εεεε** (απόφαση χρήστη 11/12): παντού, σε όποια γλώσσα κι αν είναι η οθόνη
  (`I18nService.date`). Το `type="date"` δείχνει τη μορφή του browser, γι' αυτό η ημερομηνία
  γέννησης και η προθεσμία της αγγελίας γράφονται στο `date-input`: κείμενο ηη/μμ/εεεε με κουμπί
  ημερολογίου, ενώ η φόρμα και το API κρατούν `yyyy-mm-dd`.

## 20. Υπολογιστής μισθού

Αίτημα χρήστη 11/12: ένας υπολογιστής μικτών ↔ καθαρών για μισθωτό του ιδιωτικού τομέα, ανοιχτός
σε όλους (και χωρίς σύνδεση), στο πάνω μενού («Υπολογισμός μισθού», `/salary`).

- **Από πού έρχονται οι συντελεστές:** δεν βρέθηκε επίσημο API με την κλίμακα φόρου και τις
  εισφορές, οπότε τους περνά **ο admin**, ένα έτος τη φορά, στην καρτέλα «Μισθοί». Ο υπολογιστής
  δείχνει μόνο το **ενεργό** έτος, μαζί με την πηγή και την ημερομηνία ελέγχου του, όταν υπάρχουν.
- **Οι πίνακες** (`V24`):
  - `salary_rate_years`: ένα έτος (`tax_year` μοναδικό), εισφορά εργαζομένου και εργοδότη (%),
    πλαφόν μηνιαίων αποδοχών, `source_url`, `checked_on`, `is_active` (το πολύ ένα).
  - `salary_tax_brackets`: η κλίμακα, ανά `max_age` (κενό = κάθε ηλικία) και `children`· `up_to`
    κενό = το τελευταίο κλιμάκιο.
  - `salary_tax_reductions`: η μείωση φόρου ανά αριθμό παιδιών, και πόσο λιγοστεύει
    (`phase_out_per_1000` ευρώ ανά 1.000 ευρώ πάνω από το `phase_out_from`).
- **Ηλικία και παιδιά είναι αριθμοί, όχι λίστες:** συγκρίνονται κατευθείαν, και ένα νέο όριο
  ηλικίας (π.χ. «έως 29») το περνά ο admin χωρίς αλλαγή κώδικα. Στο σχέδιο που εγκρίθηκε η ηλικία
  ήταν λίστα (`SALARY_AGE_GROUP`)· άλλαξε στην υλοποίηση για αυτόν τον λόγο.
- **Ποια κλίμακα ισχύει:** η μικρότερη ομάδα ηλικίας που χωρά τον μισθωτό και έχει κλίμακα για
  τα παιδιά του, αλλιώς η γενική· μέσα στην ομάδα, η κλίμακα με τα περισσότερα παιδιά που δεν
  ξεπερνούν τα δικά του. Το ίδιο για τη μείωση φόρου.
- **Ο υπολογισμός** ζει σε ένα σημείο, το `SalaryCalculation`:
  - εισφορές = μικτά ανά μισθό, έως το πλαφόν, × % × αριθμό μισθών·
  - φορολογητέο = μικτά − εισφορές, και φόρος ανά κλιμάκιο·
  - μείωση φόρου (το πολύ όσο ο φόρος), καθαρά = μικτά − εισφορές − φόρος·
  - **καθαρά → μικτά** με διχοτόμηση στα λεπτά: το μικρότερο μικτό που δίνει τουλάχιστον τα
    ζητούμενα καθαρά, με τον ίδιο κανόνα.
- **Η σελίδα:** μικτά ή καθαρά, ανά μήνα ή ανά έτος, 12 ή 14 μισθοί, παιδιά και ηλικία. Δείχνει
  καθαρά / μικτά ανά μήνα και ανά έτος, εισφορές, φορολογητέο, φόρο ανά κλιμάκιο, μείωση, και το
  κόστος του εργοδότη. Από μια αγγελία ανοίγει με τον μισθό της ήδη γραμμένο (`?amount=&basis=GROSS&period=ANNUAL`).
- **«≈ καθαρά» στις αγγελίες** (απόφαση χρήστη 11/12): κάτω από τον μικτό ετήσιο μισθό, στη λίστα
  και στη σελίδα της αγγελίας, με σύνδεσμο στον υπολογιστή. Μία κλήση για όλη τη σελίδα
  (`GET /api/salary/net?gross=…`), με 14 μισθούς, χωρίς παιδιά και ηλικία 35. Χωρίς ενεργό έτος δεν
  φαίνεται τίποτα.
- **Ο admin** (καρτέλα «Μισθοί»): λίστα ετών, νέο έτος (αντιγράφει το πιο πρόσφατο), αλλαγή
  συντελεστών, κλίμακας και μειώσεων, ενεργοποίηση / απενεργοποίηση. Πηγή και ημερομηνία ελέγχου είναι
  προαιρετικές (απόφαση χρήστη 14/12)· η ενεργοποίηση ενός έτους σταματά το προηγούμενο.
- **Το 2026 μπαίνει ανενεργό** (απόφαση χρήστη 11/12):
  - επίσημα επιβεβαιωμένο είναι μόνο το πλαφόν, 7.761,94 € (ΦΕΚ Β' 318/29-01-2026)·
  - η κλίμακα είναι από τις ανακοινώσεις του ν. 5246/2025 (μείωση ανά παιδί, 0% έως 25 ετών,
    9% στα 26–30 έως 20.000)·
  - **προς έλεγχο:** οι εισφορές 13,37% / 21,79%, οι μειώσεις φόρου (777 € χωρίς παιδιά έως
    1.800 € με 5) και η κλίμακα 26–30.
  - Ο admin τα ελέγχει και το ενεργοποιεί.

| endpoint | ποιος | τι κάνει |
| --- | --- | --- |
| `GET /api/salary/rates` | όλοι | οι συντελεστές του ενεργού έτους· 404 `SalaryRatesNotFound` αν δεν υπάρχει |
| `GET /api/salary/calculate` | όλοι | `?amount=&basis=GROSS\|NET&period=MONTHLY\|ANNUAL&payments=12\|14&children=&age=` → η ανάλυση |
| `GET /api/salary/net` | όλοι | `?gross=…` (έως 100) → `{grossAnnual, netPerPayment}` ανά ποσό· κενό χωρίς ενεργό έτος |
| `GET /api/salary/years` | ADMIN | όλα τα έτη, νεότερο πρώτο |
| `GET /api/salary/years/{taxYear}` | ADMIN | οι συντελεστές ενός έτους, ενεργού ή όχι |
| `POST /api/salary/years` | ADMIN | νέο έτος, ανενεργό → 201· υπάρχει → 409 `SalaryRatesAlreadyExists` |
| `PUT /api/salary/years/{taxYear}` | ADMIN | νέοι συντελεστές· κλίμακα και μειώσεις αντικαθίστανται ολόκληρες |
| `PUT` / `DELETE /api/salary/years/{taxYear}/active` | ADMIN | ενεργοποίηση / απενεργοποίηση |

- **Λάθη:** `SalaryRatesInvalidArgument` (400: ποσοστό εκτός 0–100, άδεια κλίμακα, λείπει η γενική
  κλίμακα ή η μείωση χωρίς παιδιά, ηλικία εκτός 18–100…), `SalaryInvalidArgument` (400: μισθοί εκτός
  12 / 14), `SalaryRatesNotFound` (404), `SalaryRatesAlreadyExists` (409).
- **Tests:** `SalaryCalculationTest` (κλιμάκια, πλαφόν, μείωση που λιγοστεύει, ομάδες ηλικίας και
  παιδιών, καθαρά → μικτά → καθαρά)· `SalaryIntegrationTest` (από το HTTP ως τη MySQL: ανοιχτά και
  κλειστά endpoints, νέο έτος, ενεργοποίηση, ένα ενεργό τη φορά)· στο frontend
  `salary`, `salary-rates`, `net-salary`.
- **Postman:** ο φάκελος 13 (8 αιτήματα): το «≈ καθαρά» και ο υπολογισμός χωρίς σύνδεση, 12 ή 14
  μισθοί, 401 / 403 στη διαχείριση, τα έτη και το 2026 από τον admin, ίδιο έτος → 409, κλίμακα
  χωρίς ανοιχτό κλιμάκιο → 400. Δεν αλλάζει τίποτα στη βάση.

## 21. Η σελίδα των αγγελιών

Αίτημα χρήστη 14/12: η αρχική («βρες τη θέση σου στο σύμπαν») μένει ίδια· μετά την αναζήτηση, το `/jobs`
γίνεται σελίδα σαν του kariera.gr. Χωρίς φίλτρα δείχνει **όλες** τις αγγελίες, τις νεότερες πρώτες.

- **Η σελίδα:** πάνω μπάρα αναζήτησης (κείμενο, πόλη ή «Τηλεργασία», κουμπί)· αριστερά φίλτρα με
  checkboxes που εφαρμόζονται αμέσως: κατηγορία, «μόνο με δηλωμένο μισθό», τρόπος εργασίας, τύπος
  απασχόλησης, επίπεδο εμπειρίας, κλάδος εταιρείας, εταιρεία, τεχνολογίες, και «οι δικές μου». Οι
  μεγάλες ομάδες δείχνουν 6 επιλογές και «Περισσότερα». Στο κινητό τα φίλτρα κρύβονται πίσω από ένα κουμπί.
- **Τα αποτελέσματα:** «N διαθέσιμες θέσεις εργασίας - κείμενο», ένα chip με × για κάθε ενεργό φίλτρο,
  ταξινόμηση (πιο πρόσφατες / υψηλότερος μισθός / λήγουν σύντομα), και μία αγγελία ανά γραμμή:
  λογότυπο (ή αρχικά), εταιρεία, τίτλος, πόλη · κατηγορία · τρόπος · απασχόληση · εμπειρία · «πριν από X»,
  τεχνολογίες, μισθός με «≈ καθαρά», και «X ημέρες για να κάνεις αίτηση» (κόκκινο από 3 και κάτω).
- **Όλη η αναζήτηση ζει στο URL**, άρα ένας σύνδεσμος ή το «πίσω» ξαναφέρνουν την ίδια λίστα. Η αρχική
  στέλνει πλέον `cityId` (όχι το όνομα της πόλης) και `workMode=REMOTE` για την τηλεργασία.
- **Η πόλη έγινε λίστα** (`V25`, απόφαση χρήστη): `job_postings.city_id` → `CITY`, υποχρεωτική εκτός από
  τις εξ αποστάσεως (`JobPosting.applyDetails`, και ο ίδιος κανόνας στη φόρμα, `cityUnlessRemote`). Το
  παλιό ελεύθερο κείμενο `location` πέρασε στη λίστα όπου το όνομα ταίριαζε, και η στήλη έφυγε. Έξι νέες
  πόλεις, με θέση στον χάρτη: Βόλος, Καβάλα, Χανιά, Καλαμάτα, Ρόδος, Κέρκυρα.
- **Επίπεδο εμπειρίας** (`V25`): κλειδωμένη λίστα `EXPERIENCE_LEVEL` (Junior, Mid, Senior, Lead) με το enum
  `ExperienceLevel`, υποχρεωτικό σε νέα αγγελία ή αλλαγή. Οι παλιές αγγελίες μένουν χωρίς, αφού κανείς δεν
  ξέρει τι ζητούσαν.
- **Τα φίλτρα του `GET /api/jobs`:** `q`, `cityId`, `withSalary`, και πολλαπλά (επανάληψη = «οποιοδήποτε»)
  `categoryId`, `technologyId`, `companyId`, `sectorId`, `workMode`, `employmentType`, `experienceLevel`· επιπλέον
  `status` και `mine` όπως πριν. Ο κλάδος είναι ένα `exists` στους κλάδους της εταιρείας.
- **Ταξινόμηση:** μόνο `createdAt`, `title`, `salaryMax`, `applicationDeadline` (`JobPostingService.sortable`)·
  οτιδήποτε άλλο αγνοείται. Τα κενά (χωρίς μισθό, χωρίς προθεσμία) πάνε **τελευταία**, και το `id` σπάει τις ισοπαλίες.
- **Αγγελίες επίδειξης** (απόφαση χρήστη): το `StandingJobs` φτιάχνει στην εκκίνηση πέντε φανταστικές εταιρείες
  (Nebula Labs, Orbit Pay, Comet Health, Pulsar Games, Quasar Cloud), καθεμία με Head of HR
  (`nebula`, `orbitpay`, `comethealth`, `pulsar`, `quasar`, κωδικός `Admin12345!`) και 20 ανοιχτές αγγελίες σε
  έξι πόλεις και εξ αποστάσεως. Μόνο όσες εταιρείες λείπουν· ό,τι άλλαξε κάποιος μένει. Κλείνουν μαζί με τους μόνιμους
  λογαριασμούς (`STANDING_USERS=false`).
- **Tests:** `JobPostingTest` (πόλη εκτός REMOTE, πόλη που δεν είναι της λίστας, υποχρεωτική εμπειρία)·
  `JobPostingRepositoryTest` σε MySQL (πόλη, εμπειρία, μισθός, κλάδος, ταξινόμηση με κενά στο τέλος)·
  `JobPostingRestControllerTest` (τα νέα φίλτρα από το query string)· στο frontend `job-list`, `job-form`, `job-search`.
- **Postman:** `cityId` και `experienceLevel` στις αγγελίες, και το βήμα «Filter by city, experience and salary».

## 22. Βιογραφικό στον λογαριασμό

Αίτημα χρήστη 14/12: ο υποψήφιος κρατά ένα βιογραφικό στον λογαριασμό του, προαιρετικά από την
εγγραφή, και η φόρμα της αίτησης το προτείνει.

- **Στήλες** (`V26`): `cv_file_name`, `cv_size_bytes`, `cv_storage_path` στο `user_details`. Ο τύπος
  είναι πάντα PDF, άρα δεν κρατιέται. Μόνο υποψήφιος (`User.changeCv`, αλλιώς `EntityInvalidStateException`).
- **Η αίτηση κρατά δικό της αντίγραφο.** Χωρίς αρχείο στην αίτηση, το `ApplicationService.apply` αντιγράφει
  το αρχείο του λογαριασμού σε νέο όνομα (`FileStorageService.copyCv`). Έτσι η εταιρεία βλέπει πάντα αυτό
  που της στάλθηκε, ακόμη κι αν ο υποψήφιος αλλάξει ή σβήσει αργότερα το βιογραφικό του λογαριασμού.
  Χωρίς αρχείο και χωρίς βιογραφικό λογαριασμού → `CvInvalidArgument` (400).
- **Αλλαγή:** το νέο αρχείο γράφεται πρώτα· το παλιό σβήνεται μόνο αν περάσει το commit (`UploadedFiles.replaceCv`).
- **API:** `PUT /api/account/cv` (multipart `file`), `GET /api/account/cv` (λήψη, με το αρχικό όνομα),
  `DELETE /api/account/cv`· μόνο `ROLE_CANDIDATE` (403 για τους άλλους). Το `UserReadOnlyDTO` δίνει
  `cvFileName` και `cvSizeBytes`, ποτέ τη διαδρομή.
- **Εγγραφή:** το `POST /api/auth/register` δέχεται και multipart: το ίδιο JSON στο μέρος `data` και το PDF
  στο `cv`. Χωρίς αρχείο μένει το JSON όπως πριν. Το βιογραφικό γράφεται στην ίδια συναλλαγή με τον λογαριασμό.
- **Frontend:** component `cv-upload` (όνομα, μέγεθος, Ανέβασμα / Αλλαγή / Λήψη / Αφαίρεση· ο έλεγχος PDF και
  5 MB στο `shared/cv.ts`). Στον λογαριασμό ανεβαίνει αμέσως· στην εγγραφή κρατιέται ως το τελευταίο βήμα.
  Στην αγγελία, αν υπάρχει βιογραφικό λογαριασμού, είναι προεπιλεγμένο («Το βιογραφικό του λογαριασμού μου»)
  με επιλογή «Άλλο αρχείο, μόνο για αυτή την αίτηση»· αλλιώς ζητά αρχείο, με σύνδεσμο προς τον λογαριασμό.
- **Tests:** `UserCvTest`, `ApplicationServiceTest` (αντίγραφο / 400), `FileStorageServiceTest` (το αντίγραφο ζει
  μετά τη διαγραφή του αρχικού), `ApplicationRestControllerTest`, και σε MySQL το
  `IdentityFlowIntegrationTest` (εγγραφή με βιογραφικό → αίτηση χωρίς αρχείο → αλλαγή και διαγραφή του λογαριασμού
  → η αίτηση δίνει ακόμη το αρχικό· 400 χωρίς κανένα· 403 για εργοδότη). Στο frontend `cv-upload`, `cv`, `register`, `auth.service`.
- **Postman:** «Keep a CV in the account», «My CV», «Apply with the CV of the account», «Only a candidate keeps a CV».

## 23. Σύνδεση με Google και GitHub

Αίτημα χρήστη 14/12. Οι αποφάσεις του:
- **νέος πίνακας** `user_identities` (`V27`), όχι στήλες στο `users`·
- **επιβεβαιωμένο email που υπάρχει ήδη → ο λογαριασμός συνδέεται αυτόματα**·
- **κωδικός πρόσβασης προαιρετικός** για όποιον γράφεται μέσω παρόχου.

**Η ροή**

1. Η οθόνη ρωτά `GET /api/auth/providers` και δείχνει «Συνέχεια με Google / GitHub» μόνο για όσους πάροχους
   έχουν `*_CLIENT_ID` **και** `*_CLIENT_SECRET` στο `.env` (`OAuthProviders`). Χωρίς κανέναν, το backend
   ξεκινά κανονικά, χωρίς `oauth2Login` — έτσι τρέχουν και τα tests.
2. Το κουμπί είναι απλός σύνδεσμος: `/api/auth/oauth2/authorization/{google|github}` → πάροχος →
   `/api/auth/oauth2/code/{provider}`. Εδώ το Spring Security κρατά το `state` του OAuth σε session, και
   το `OAuthRedirects` το κλείνει αμέσως μετά. Το υπόλοιπο API μένει stateless.
3. Το `OAuthLoginService.resolve` αποφασίζει, με αυτή τη σειρά:
   - **(πάροχος, subject)** ήδη στο `user_identities` → login·
   - αλλιώς **επιβεβαιωμένο email** που ήδη υπάρχει → νέα γραμμή `user_identities` και login·
   - αλλιώς **εγγραφή**.

   Χωρίς επιβεβαιωμένο email: `#error=email`. Το GitHub το δίνει από το `/user/emails` (scope `user:email`,
   `GitHubUserService`), το Google από το `email_verified`.
4. Ο browser πάει στο `/oauth#ticket=…`. Το εισιτήριο είναι στο **fragment**, άρα δεν φτάνει σε server ούτε
   γράφεται σε logs. Η οθόνη το σβήνει αμέσως από τη γραμμή διευθύνσεων και το ανταλλάσσει στο
   `POST /api/auth/oauth/ticket`:
   - **login:** το συνηθισμένο `AuthenticationResponseDTO`. Γράφει `LOGIN_OK` στο `user_log` και
     `last_login` στη γραμμή του παρόχου. Λύνει και το κλείδωμα από λάθος κωδικούς: ο πάροχος απέδειξε ποιος
     είναι. Ο ανενεργός λογαριασμός παίρνει `ACCOUNT_DISABLED`.
   - **signup:** email, όνομα, πάροχος και ένα νέο `identityToken`. Η οθόνη εγγραφής ανοίγει με το email
     κλειδωμένο και χωρίς βήμα κωδικού. Το `POST /api/auth/register` (και `/register/employer`) παίρνει
     `identityToken` στη θέση του `verificationToken`:
     - **ακριβώς ένα** από τα δύο (`emailProven`)·
     - κωδικός πρόσβασης μόνο χωρίς πάροχο (`passwordGiven`).

     Ο νέος χρήστης δεν έχει κωδικό. Αν θέλει, ορίζει τον πρώτο του από τον λογαριασμό, χωρίς τωρινό (§27).
     Μετά την εγγραφή, το ίδιο `identityToken` γίνεται εισιτήριο login, και η οθόνη συνδέει τον χρήστη
     χωρίς δεύτερο γύρο στον πάροχο.

**Τα εισιτήρια** (`OAuthTickets`)
- Ζουν στη μνήμη, ως SHA-256.
- Login: 2 λεπτά, μία χρήση. Εγγραφή: 30 λεπτά, και ξαναχρησιμοποιείται όσο αποτυγχάνει η φόρμα.
- Λάθος, ληγμένο ή ήδη χρησιμοποιημένο → `400 OAUTH_TICKET_INVALID`.
- Μια επανεκκίνηση τα χάνει, και ο χρήστης απλώς ξαναπατά το κουμπί. Με περισσότερα από ένα backend θα
  χρειαζόταν κοινή αποθήκη.

**Τι δεν κρατάμε:** τα access tokens του Google / GitHub (`NoProviderTokens`). Χρειάζονται μόνο για να
διαβαστεί ποιος είναι ο χρήστης, μέσα στην ίδια κλήση.

**Οι δύο εφαρμογές OAuth** (μία φορά, από τον ιδιοκτήτη του project):
- **Google:** console.cloud.google.com
  - APIs & Services → OAuth consent screen (External· scopes `openid`, `email`, `profile`)·
  - Credentials → Create credentials → OAuth client ID → Web application·
  - Authorized redirect URI: `http://localhost:8080/api/auth/oauth2/code/google`·
  - το Client ID και το Client secret μπαίνουν στο `.env` ως `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET`.
- **GitHub:** github.com → Settings → Developer settings → OAuth Apps → New OAuth App
  - Homepage URL: `http://localhost:4200`·
  - Authorization callback URL: `http://localhost:8080/api/auth/oauth2/code/github`·
  - Generate a new client secret· στο `.env` ως `GITHUB_CLIENT_ID` / `GITHUB_CLIENT_SECRET`.
- Σε άλλη διεύθυνση αλλάζει το `http://localhost:8080` των callbacks. Το `FRONTEND_URL` λέει πού γυρίζει ο browser.

**Tests**
- Backend:
  - `OAuthLoginIntegrationTest` (MySQL): νέο email → εγγραφή χωρίς κωδικό → login με το ίδιο εισιτήριο·
    γνωστό email → αυτόματη σύνδεση· χωρίς email → τίποτα· έλεγχοι του DTO·
  - `OAuthPiecesTest`: προφίλ Google / GitHub, επιλογή email του GitHub, λήξη και μία χρήση εισιτηρίων.
- Frontend: `oauth` (η σελίδα επιστροφής), `register` (εγγραφή με πάροχο, ληγμένο εισιτήριο), `auth.service`.
- Ο γύρος στον ίδιο τον πάροχο ελέγχεται μόνο με τα πραγματικά κλειδιά, στον browser.
- **Postman:** φάκελος «14. Login with Google or GitHub».

## 24. Ο λογαριασμός GitHub του υποψηφίου

Αίτημα χρήστη 14/12: link προς το GitHub του υποψηφίου, στην εγγραφή και στον λογαριασμό. Αποφάσεις χρήστη:
- **μόνο υποψήφιοι**, όπως το βιογραφικό·
- **η εταιρεία το βλέπει** σε κάθε αίτηση του υποψηφίου·
- **προσυμπλήρωση** όταν η εγγραφή γίνεται μέσω GitHub (§23).

**Τι κρατάμε**
- Μόνο το **username**, στη στήλη `user_details.github_username` (`V28`). Ο σύνδεσμος είναι πάντα
  `https://github.com/<username>`, άρα κανένα άλλο URL δεν μπαίνει ποτέ στη βάση ούτε σε σελίδα.
- Οι κανόνες του GitHub: 1 έως 39 λατινικά γράμματα, ψηφία και μονές παύλες, όχι παύλα στην αρχή ή στο τέλος.
  Τους ελέγχουν τρία σημεία:
  - το DTO (`GitHubRule`, μαζί με το `@Size`)·
  - η βάση (`ck_user_details_github`)·
  - η οθόνη (`shared/github.ts`).
- Κενό σημαίνει «κανένας λογαριασμός»· από τον λογαριασμό, κενό πεδίο σβήνει όποιον υπήρχε.
- Ο εργοδότης δεν έχει πεδίο: ο server το αγνοεί, και το `User.changeGithubUsername` αρνείται μη υποψήφιο.

**Η οθόνη**
- Πεδίο με πρόθεμα `github.com/`:
  - στην εγγραφή, στο «Προφίλ»·
  - στον λογαριασμό, δίπλα στην εργασιακή κατάσταση.
- Ο χρήστης μπορεί να επικολλήσει ολόκληρο το link (`https://github.com/user`, `github.com/user/`, `@user`). Μόλις
  φύγει ο κέρσορας, μένει μόνο το username, και μόνο αυτό στέλνεται.
- Ο server δέχεται μόνο το username: ένα link στο API είναι `400 VALIDATION_ERROR` στο `githubUsername`.
- Μέσω GitHub, το `OAuthSignupDTO.githubUsername` (το `login` του GitHub) γεμίζει το πεδίο. Ο χρήστης μπορεί να το
  αλλάξει ή να το σβήσει.
- Στην αίτηση η εταιρεία βλέπει `github.com/<username>` δίπλα στο email και στην πόλη (`candidateGithub`), σε νέα
  καρτέλα με `rel="noopener noreferrer"`.

**Tests**
- Backend: `IdentityFlowIntegrationTest` (MySQL).
  - Λάθος username στην εγγραφή → 400. Σωστό → στον λογαριασμό.
  - Η εταιρεία το βλέπει στην αίτηση.
  - Από τον λογαριασμό: αλλαγή, 400 για λάθος, κενό → σβήνεται.
  - Η βάση αρνείται `-bad`.
- Backend, προσυμπλήρωση: `OAuthLoginIntegrationTest` και `OAuthPiecesTest`.
- Frontend: `github`, `register`, `account`.
- **Postman:** «A candidate changes their technologies» (με GitHub) και «A GitHub username, not a link».

## 25. Φωτογραφία προφίλ και εγγραφή με ένα κλικ

Αίτημα χρήστη 14/12. Οι αποφάσεις του:
- **φωτογραφία για όλους**, και ο αστροναύτης μόνο όσο δεν υπάρχει φωτογραφία·
- **αυτόματη φωτογραφία:** του Google / GitHub, αλλιώς από το Gravatar με το email·
- **όλο το προφίλ του υποψηφίου προαιρετικό** (εργασιακή κατάσταση, ειδικότητες, ημερομηνία γέννησης,
  πόλη, τεχνολογίες)· όνομα και επώνυμο μένουν υποχρεωτικά·
- **εγγραφή με Google ή GitHub χωρίς φόρμα** για τον υποψήφιο, με **username το ίδιο το email**.

**Εγγραφή με ένα κλικ** (`ProviderSignup`)
- Νέο email από Google / GitHub, με όνομα **και** επώνυμο από τον πάροχο → νέος υποψήφιος και login,
  στο ίδιο `POST /api/auth/oauth/ticket` (§23). Username = το email, χωρίς κωδικό (§27).
- Η φόρμα της §23 ανοίγει μόνο όταν:
  - το κουμπί πατήθηκε από την εγγραφή **εργοδότη** (`employer: true` στο αίτημα· χρειάζεται εταιρεία)·
  - ο πάροχος δεν έδωσε επώνυμο (συχνό στο GitHub).
- Το email καλωσορίσματος φεύγει στη γλώσσα της οθόνης (`language` στο αίτημα).
- **`V29`:** το `user_credentials.username` έγινε `VARCHAR(150)`, όσο το email. Ένα username που είναι το
  email ακολουθεί κάθε αλλαγή του email (`User.changeEmail`), ώστε να μη μείνει ελεύθερο ένα παλιό email
  ως username κάποιου άλλου. Το login δεν αλλάζει: με «@» ψάχνει στο email.

**Η αυτόματη φωτογραφία** (`ProfilePhotos`)
- Μετά το commit κάθε νέου λογαριασμού (εγγραφή υποψηφίου ή εργοδότη, recruiter από τον Head of HR),
  ασύγχρονα, ώστε η εγγραφή να μην περιμένει.
- Πηγές, με τη σειρά:
  1. η φωτογραφία του παρόχου, μόνο από `*.googleusercontent.com` ή `avatars.githubusercontent.com`, μόνο
     HTTPS, χωρίς θύρα, σε 256 px·
  2. το Gravatar: `https://gravatar.com/avatar/<SHA-256 του email>?s=256&d=404`. Χωρίς Gravatar → 404, και
     μένει ο αστροναύτης.
- Ο server κατεβάζει την εικόνα **μία φορά** (5 s, έως 2 MB, χωρίς redirects) και την κρατά στο
  `uploads/images`, με τον ίδιο έλεγχο τύπου από τα πρώτα bytes. Ο browser του επισκέπτη δεν ζητά τίποτα
  από Google / GitHub / Gravatar.
- Αν ο χρήστης ανέβασε ήδη δική του, η δική του μένει και η κατεβασμένη σβήνεται.
- **Ιδιωτικότητα:** στο Gravatar φεύγει μόνο το SHA-256 του email, και μόνο από τον server. Κλείνει με
  `PROFILE_PHOTOS=false` στο `.env`· τα tests τρέχουν πάντα κλειστά (`build.gradle`).

**Η οθόνη**
- Ο λογαριασμός έχει φωτογραφία για κάθε ρόλο, με τον αστροναύτη ως προεπισκόπηση όσο δεν υπάρχει. Το popup
  `avatar-picker` και το 409 `AvatarInvalidState` καταργήθηκαν.
- Μετά τη σύνδεση με Google / GitHub χωρίς φωτογραφία, η οθόνη ξαναζητά το `GET /api/auth/me` κάθε 1,5 s,
  έως 5 φορές, ώσπου να φανεί η φωτογραφία που κατεβαίνει ασύγχρονα (`AuthService.awaitPhoto`).
- Εγγραφή και λογαριασμός: χωρίς «υποχρεωτικό» στα πεδία του προφίλ. Η πόλη μένει υποχρεωτική μόνο για τον
  εργοδότη (έδρα εταιρείας).

**Tests**
- Backend: `ProfilePhotosTest` (σειρά πηγών, hash του Gravatar, μόνο γνωστοί hosts, η φωτογραφία του
  χρήστη μένει, κλειστό = καμία κλήση)· `OAuthLoginIntegrationTest` (νέος υποψήφιος με ένα κλικ, εργοδότης
  και χωρίς επώνυμο → φόρμα)· `UserJobCategoriesTest` (κενό προφίλ, username που ακολουθεί το email)·
  `EmployerSignupIntegrationTest` (ο υποψήφιος ανεβάζει φωτογραφία).
- Frontend: `avatars`, `image-upload`, `account-menu`, `account`, `register`, `oauth`, `auth.service`.
- **Postman:** «A candidate uploads a profile picture too» και «The candidate removes it».

## 26. Διαγραφή λογαριασμού από τον admin

Αίτημα χρήστη 14/12: ο admin διαγράφει έναν λογαριασμό, αφού πρώτα τον απενεργοποιήσει. Οι αποφάσεις του:
- οι **αιτήσεις** του υποψηφίου μένουν στην εταιρεία, **ανώνυμες**·
- οι **αγγελίες και οι ενέργειες** ενός εργοδότη / recruiter μένουν στην εταιρεία.

**Γιατί μένει η γραμμή του `users`**
- Τα `created_by` / `updated_by` όλων των πινάκων είναι FK στο `users`, και οι triggers (`bu_`) δεν αφήνουν
  να αλλάξει ποτέ το `created_by`. Μια γραμμή που έγραψε ο χρήστης δείχνει σε αυτόν για πάντα.
- Γι' αυτό η γραμμή του `users` μένει, με κενό όνομα και επώνυμο: κρατά μόνο το `id` και το `uuid`. Ο
  λογαριασμός χωρίς `user_details` είναι ο διαγραμμένος (`User.isDeleted()`).

**Τι σβήνεται** (`AccountEraser`, σε ένα transaction)
- Οι γραμμές του: `user_details`, `user_credentials`, `user_roles`, `user_log`, `user_job_categories`,
  `user_technologies`, `user_identities`, `recruiter_profiles`, και οι κωδικοί του `verification_codes`
  (με το `user_id` ή το email του).
- Τα αρχεία του, μετά το commit: φωτογραφία, βιογραφικό του λογαριασμού, βιογραφικά των αιτήσεων.
- Στις αιτήσεις του: η συνοδευτική επιστολή και το βιογραφικό. **`V30`:** οι στήλες `cv_*` του
  `applications` δέχονται NULL, με `CHECK` ότι το βιογραφικό υπάρχει ολόκληρο ή καθόλου.
- Μια ανοιχτή αίτηση κλείνει σαν να την απέσυρε ο ίδιος (`WITHDRAWN`)· μια ανοιχτή πρόταση σαν να την
  αρνήθηκε (`DECLINED`). Μια πρόσληψη μένει όπως είναι.
- Το email και το username είναι πάλι ελεύθερα για νέα εγγραφή.

**Τι μένει**
- Οι αγγελίες, το ιστορικό των σταδίων και οι συνεντεύξεις που έγραψε: δείχνουν ακόμη στη γραμμή του.
- Στο API ο διαγραμμένος βγαίνει με `uuid` και `fullName: null`· οι οθόνες γράφουν «Διαγραμμένος χρήστης».
  Η λήψη του βιογραφικού απαντά 404.
- Η εταιρεία μένει· ο Head of HR δεν απενεργοποιείται, αν είναι ο τελευταίος (§14), άρα ούτε
  διαγράφεται.

**API και οθόνη**
- `DELETE /api/users/{uuid}` (admin) → 204. Ενεργός λογαριασμός → 409 `UserInvalidState`· ανύπαρκτος ή ήδη
  διαγραμμένος → 404. Ο admin δεν διαγράφει τον εαυτό του, αφού δεν απενεργοποιείται.
- Στη λίστα λογαριασμών του admin, δίπλα στην «Ενεργοποίηση» ενός απενεργοποιημένου, το εικονίδιο του κάδου.
  Η εξήγηση είναι στο hover· το κλικ ρωτά «Οριστική διαγραφή;» στην ίδια γραμμή.
- Ένας μόνιμος λογαριασμός (`StandingUsers`) που διαγράφεται ξαναφτιάχνεται στην επόμενη εκκίνηση.

**Tests**
- Backend: `IdentityFlowIntegrationTest` (υποψήφιος με αίτηση: 409, απενεργοποίηση, 204, 404, η αίτηση
  ανώνυμη, χωρίς βιογραφικό, το αρχείο σβήστηκε, ξανά εγγραφή με το ίδιο email)·
  `EmployerSignupIntegrationTest` (ο recruiter φεύγει, η αγγελία μένει χωρίς όνομα)· `UserServiceTest`·
  `ApplicationTest`.
- Frontend: `admin` (κουμπί μόνο σε απενεργοποιημένο, ερώτηση, ακύρωση, διαγραφή), `application-detail`.
- **Postman** (φάκελος 12): «A recruiter to delete» ως «Deleted once».

## 27. Πρώτος κωδικός για λογαριασμό από Google / GitHub

Αίτημα χρήστη 15/12: ένας λογαριασμός που γράφτηκε με Google ή GitHub ορίζει κωδικό από τον λογαριασμό,
για να μπαίνει και με username ή email και κωδικό. Τωρινό κωδικό δεν έχει, οπότε το πεδίο δεν φαίνεται.

**Βάση (`V31`, σχήμα εγκεκριμένο από τον χρήστη)**
- Το `user_credentials.password_hash` δέχεται NULL: NULL = ο λογαριασμός δεν έχει κωδικό. Χωρίς νέα στήλη.
- Ως τώρα αυτοί οι λογαριασμοί έπαιρναν έναν τυχαίο κωδικό. Το `V31` τους περνά σε NULL: όσοι γράφτηκαν
  μαζί με τον λογαριασμό του παρόχου τους (`user_identities.created` μέσα σε 5″ από το `users.created`)
  και δεν έχουν αλλάξει κωδικό από τότε. Ένας παλιός λογαριασμός που συνδέθηκε αργότερα με Google μένει όπως
  είναι.

**Κανόνες**
- Η εγγραφή με ένα κλικ (§25) και η φόρμα με εισιτήριο παρόχου (§23) γράφουν λογαριασμό χωρίς κωδικό.
- Login με κωδικό σε λογαριασμό χωρίς κωδικό: 401, με το ίδιο μήνυμα και τον ίδιο χρόνο όπως κάθε λάθος.
- `PUT /api/account/password`: το `currentPassword` ζητείται μόνο όταν υπάρχει κωδικός. Ο πρώτος κωδικός
  ορίζεται χωρίς αυτό, και από εκεί και πέρα ζητείται κανονικά. Όπως κάθε αλλαγή, αποσυνδέει τις άλλες
  συσκευές.
- Το «Ξέχασες τον κωδικό;» ορίζει κι αυτό κωδικό, με τον κωδικό στο email.
- Ο χρήστης στο API έχει `hasPassword`.

**Οθόνη**
- `/account`: όσο δεν υπάρχει κωδικός, η ενότητα λέγεται «Ορισμός κωδικού», χωρίς «Τωρινός κωδικός», και
  το κουμπί «Ορισμός κωδικού». Μετά: «Ο κωδικός ορίστηκε.», και η ενότητα γίνεται η κανονική.
- Μια επιστροφή από τον πάροχο που απέτυχε (π.χ. «Πίσω» ή F5 πάνω στη σελίδα του Google) φέρνει
  `/oauth#error=failed&provider=google`: η οθόνη δείχνει «Δοκίμασε ξανά με Google», με το returnUrl της
  πρώτης προσπάθειας.

**Tests**
- Backend: `OAuthLoginIntegrationTest` (χωρίς κωδικό μετά την εγγραφή, login 401, πρώτος κωδικός χωρίς
  τωρινό, login με αυτόν, μετά ο τωρινός ζητείται)· `OAuthRedirectIntegrationTest` (ο πάροχος στο λάθος).
- Frontend: `account` (ορισμός κωδικού), `oauth` (κουμπί «Δοκίμασε ξανά»).

## 28. Συνομιλίες recruiter - υποψηφίου

Αίτημα χρήστη 15/12: συνομιλίες σε στυλ Messenger ανάμεσα σε recruiter και υποψήφιο, με αρχεία, διαγραφή,
σίγαση και ειδοποιήσεις μέσα στην εφαρμογή.

**Αποφάσεις του χρήστη**
- Μόνο ο recruiter ξεκινά συνομιλία· ο υποψήφιος απαντά.
- Ο recruiter γράφει μόνο σε όσους έκαναν αίτηση στην εταιρεία του: κουμπί «Μήνυμα» στη σελίδα της αίτησης.
- Διαγραφή «μόνο για μένα». Όταν τη διαγράψουν και οι δύο, τα μηνύματα και τα αρχεία τους σβήνονται οριστικά.
- Ζωντανές ειδοποιήσεις (SSE) και αριθμός στο κουμπί των συνομιλιών.
- Όπως στο Messenger: οι συνομιλίες ανοίγουν σε παράθυρα κάτω δεξιά (αίτημα του χρήστη, ίδια μέρα).

**Βάση (`V32`, σχήμα εγκεκριμένο από τον χρήστη)**
- `conversations`: recruiter, υποψήφιος, εταιρεία, `last_message_at`. Μία συνομιλία ανά ζευγάρι
  (`UNIQUE (recruiter_id, candidate_id)`), ό,τι αγγελίες κι αν αφορά.
- `conversation_participants`: μία γραμμή ανά άτομο, με `is_muted`, `cleared_at` (η διαγραφή «για μένα») και
  `last_read_at` (τα αδιάβαστα και το «Διαβάστηκε»).
- `messages`: κείμενο έως 4000 χαρακτήρες και / ή ένα αρχείο. Τα τέσσερα πεδία του αρχείου είναι όλα NULL ή όλα
  συμπληρωμένα, και ένα μήνυμα έχει κείμενο ή αρχείο (`CHECK`).

**Κανόνες**
- Αρχεία: PDF, PNG, JPEG, WebP, Word (DOCX) και Excel (XLSX), έως 5 MB. Ο τύπος βγαίνει από τα πρώτα bytes, όχι
  από το όνομα (DOCX και XLSX: ZIP με φάκελο `word/` ή `xl/`). Αποθηκεύονται στο `uploads/messages/`.
- PDF και εικόνες ανοίγουν μέσα στην εφαρμογή (`inline`)· Word και Excel κατεβαίνουν (`attachment`).
- Διαγραφή: ό,τι ήρθε πριν από αυτήν δεν φαίνεται πια σε όποιον τη διέγραψε. Ένα νέο μήνυμα τη φέρνει πίσω στη
  λίστα, μόνο με τα νέα μηνύματα. Όταν τη διαγράψουν και οι δύο, σβήνονται τα μηνύματα ως την πρώτη διαγραφή,
  και αν δεν μείνει κανένα, και η συνομιλία.
- Σίγαση: δεν ανοίγει παράθυρο και δεν μετρά στο κουμπί των συνομιλιών· στη λίστα μένει έντονη με τα αδιάβαστά της.
- Διαγραφή λογαριασμού (§26): οι συνομιλίες του σβήνονται ολόκληρες, και για τους δύο, με τα αρχεία τους.
- Ζωντανά: `GET /api/events` (`text/event-stream`), με γεγονότα `message`, `read` και `changed`. Φεύγουν μετά
  το commit· ένα σχόλιο `ping` κάθε 25″ κρατά τη σύνδεση ανοιχτή. Η αποσύνδεση και η απενεργοποίηση κλείνουν
  τις συνδέσεις του χρήστη. Στο Docker, το nginx δεν κρατά buffer για το `/api/events`.
- Το frontend διαβάζει τη ροή με `fetch` (όχι `EventSource`), ώστε το token να πηγαίνει στο header και όχι
  στο URL. Αν κοπεί, ξαναδοκιμάζει σε 1, 2, 5, 10 και 30″· σε 401 / 403 σταματά.

**Οθόνες**
- Στρογγυλό κουμπί συνομιλιών κάτω δεξιά, σε κάθε σελίδα εκτός από τη `/messages`, με τις συνομιλίες που έχουν
  αδιάβαστα (9+ από 10 και πάνω). Ανοίγει προς τα πάνω ένα συρτάρι με τη λίστα· κάθε συνομιλία ανοίγει σε
  παράθυρο. Στο τέλος, «Όλες οι συνομιλίες» πηγαίνει στη σελίδα `/messages`. Κλείνει με Escape ή με κλικ έξω.
- **Παράθυρα κάτω δεξιά**, σε κάθε σελίδα εκτός από τη `/messages`:
  - έως τρία ανοιχτά, όσα χωρούν στο πλάτος· το παλιότερο κατεβαίνει·
  - κεφαλίδα με φωτογραφία, όνομα και εταιρεία, σίγαση, διαγραφή, «−» (κατεβαίνει) και «×» (κλείνει)·
  - όσα κατεβαίνουν μένουν ως στρογγυλά κεφάλια στη δεξιά άκρη, πάνω από το κουμπί, με τα νέα τους μηνύματα, έως έξι·
  - νέο μήνυμα σε συνομιλία που δεν είναι ανοιχτή: ανοίγει παράθυρο χωρίς να πάρει το focus, με φωτισμένη
    κεφαλίδα μέχρι να το πατήσει ο χρήστης· αν είναι κεφάλι, το μήνυμα φαίνεται δίπλα του για 6″·
  - ένα παράθυρο διαβάζεται όταν πάρει focus· η σελίδα `/messages` όταν ανοίξει·
  - στο κινητό ένα παράθυρο σε όλη την οθόνη, και ένα νέο μήνυμα μένει κεφάλι·
  - μετά από ανανέωση της σελίδας ξαναβγαίνουν, για τον ίδιο χρήστη (`sessionStorage`)· η αποσύνδεση τα κλείνει.
  - Το «Μήνυμα» της αίτησης ανοίγει τη συνομιλία σε παράθυρο.
- `/messages`: αριστερά η λίστα (avatar, όνομα, εταιρεία, τελευταίο μήνυμα, ώρα ή ημερομηνία, αδιάβαστα,
  σίγαση), δεξιά η συνομιλία. Δικά μου μηνύματα μπλε δεξιά, του άλλου γκρι αριστερά με avatar, ημερομηνία ανά
  μέρα. «Διαβάστηκε» όπως στο Messenger: η μικρή φωτογραφία του άλλου κάτω από το τελευταίο δικό μου μήνυμα
  που διάβασε (με όνομα και ώρα στο hover), και ✓ «Στάλθηκε» κάτω από το τελευταίο μου όσο δεν το έχει διαβάσει·
  αλλάζει ζωντανά, και φαίνεται και στη λίστα. Όταν ο άλλος έχει απαντήσει, δεν μπαίνει σημάδι. Enter στέλνει, Shift+Enter αλλάζει γραμμή.
  Κουμπί emoji δίπλα στον συνδετήρα, σε τέσσερις ομάδες (φατσούλες, χειρονομίες, καρδιές και σύμβολα, δουλειά,
  χωρίς σημαίες), που μπαίνουν στη θέση του κέρσορα. Ένα μήνυμα με 1–3 emoji μόνο φαίνεται μεγάλο, χωρίς φούσκα. Τα παλιότερα φορτώνουν
  με κύλιση προς τα πάνω. Στο κινητό: πρώτα η λίστα, και η συνομιλία στη θέση της με «πίσω».

**Tests**
- Backend: `ConversationIntegrationTest` (ποιος ξεκινά, ποιος βλέπει, αρχεία, σίγαση, διαγραφή, ζωντανά,
  διαγραφή λογαριασμού), `ConversationTest` (μοντέλο), `FileStorageServiceTest` (τύπος από τα bytes).
- Frontend: `chat-events.service`, `chat-dock.service`, `chat-dock`, `chat-menu`, `chat-thread`, `messages`,
  `navbar`, `application-detail`.
- Postman: φάκελος 15.

## 29. Κέντρο ειδοποιήσεων

Αίτημα χρήστη 16/12: στην αρχική, μόλις μπει, ο χρήστης βλέπει τι νέο υπάρχει: νέα αίτηση στην αγγελία του,
αλλαγή στην κατάσταση μιας αίτησης κ.λπ.

**Αποφάσεις του χρήστη**
- Νέος πίνακας (`V33`), με «διαβάστηκε» ανά ειδοποίηση.
- Στην αρχική **και** καμπανάκι στη μπάρα, που ανοίγει την ίδια λίστα από κάθε σελίδα.
- Από την πλευρά της εταιρείας ειδοποιούνται **όλοι** οι ενεργοί recruiters της, όπως όλοι διαχειρίζονται όλες
  τις αγγελίες της.
- Γεγονότα: νέα αίτηση, αλλαγή κατάστασης (προς τον υποψήφιο), απάντηση του υποψηφίου (αποδοχή, άρνηση,
  απόσυρση), και αγγελία που καλύφθηκε.

**Βάση (`V33`)**
- Λίστα `NOTIFICATION_TYPE`: `NT_NEW_APPLICATION`, `NT_APPLICATION_STATUS`, `NT_POSTING_FILLED` (κλειδωμένη, δεμένη
  σε enum).
- `notifications`: παραλήπτης, τύπος, αγγελία, αίτηση (κενή όταν αφορά όλη την αγγελία), η κατάσταση **τη στιγμή**
  της ειδοποίησης, η συνέντευξη (ώστε να κρατά τη δική της ημερομηνία κι όταν οριστεί νέος γύρος) και `read_at`.
  Κατάσταση και συνέντευξη μόνο μαζί με αίτηση (`CHECK`). Indexes `(user_id, created)` για τη λίστα και
  `(user_id, read_at)` για τον αριθμό.
- **Το κείμενο δεν αποθηκεύεται.** Το φτιάχνει η οθόνη από τύπο και κατάσταση, στη γλώσσα του χρήστη, οπότε
  αλλάζει μαζί με τη γλώσσα και δεν χρειάζεται μετάφραση στη βάση.

**Ποιος μαθαίνει τι**

| Γεγονός | Παραλήπτης | Τύπος / κατάσταση |
| --- | --- | --- |
| Νέα αίτηση | οι recruiters της εταιρείας | `NEW_APPLICATION` / `SUBMITTED` |
| Αξιολόγηση, συνέντευξη (με ημερομηνία), πρόταση, απόρριψη | ο υποψήφιος | `APPLICATION_STATUS` / `SCREENING`, `INTERVIEW`, `OFFERED`, `REJECTED` |
| Αποδοχή, άρνηση πρότασης, απόσυρση | οι recruiters της εταιρείας | `APPLICATION_STATUS` / `HIRED`, `DECLINED`, `WITHDRAWN` |
| Καλύφθηκαν όλες οι θέσεις | οι recruiters της εταιρείας | `POSTING_FILLED`, χωρίς αίτηση |
| Η αίτηση έκλεισε επειδή καλύφθηκαν οι θέσεις | ο υποψήφιος | `POSTING_FILLED` / `REJECTED`, με την αίτηση |

**Κανόνες**
- Η ειδοποίηση γράφεται **αμέσως μετά το commit** της ενέργειας, σε δική της συναλλαγή (`Notifier`, από το
  `ApplicationService`): αν η ενέργεια αποτύχει, καμία ειδοποίηση· αν αποτύχει η ειδοποίηση, η ενέργεια μένει.
  Όχι μέσα στην ίδια συναλλαγή: το INSERT με foreign key προς την αγγελία κλειδώνει τη γραμμή της, και δύο
  ταυτόχρονες προτάσεις για την τελευταία θέση έπεφταν σε deadlock αντί για το 409 του optimistic locking
  (docs/01 §3.6). Το βρήκε το `ConcurrentOfferTest`. Το ζωντανό γεγονός φεύγει μετά το commit της ειδοποίησης.
- Κανείς δεν ειδοποιείται για τη δική του ενέργεια, ούτε η εταιρεία για τις ενέργειες των recruiters της.
- Όταν ο admin διαγράφει λογαριασμό υποψηφίου (§26), οι ανοιχτές αιτήσεις του κλείνουν **χωρίς** ειδοποίηση· οι
  ειδοποιήσεις του ίδιου σβήνονται μαζί με τον λογαριασμό.
- Ζωντανά, από το ίδιο `GET /api/events` (§28): `notification` με την ειδοποίηση, και `notifications` όταν
  διαβάστηκαν σε άλλη καρτέλα, ώστε να ξαναμετρήσει το καμπανάκι. Σε κάθε (επανα)σύνδεση η οθόνη ξαναδιαβάζει.
- Ο admin δεν έχει ειδοποιήσεις (403), όπως δεν βλέπει αιτήσεις.
- Δεν σβήνονται με τον χρόνο· αν μεγαλώσουν, το καθάρισμα είναι ξεχωριστή απόφαση.

**Οθόνες**
- **Αρχική:** στην κορυφή, «Τα νέα σου» με έως 5 αδιάβαστες, τον αριθμό τους, «Σήμανση όλων ως διαβασμένων» και
  «Όλες οι ειδοποιήσεις». Χωρίς αδιάβαστες δεν φαίνεται καθόλου (απόφαση χρήστη, ίδια μέρα)· εμφανίζεται μόλις
  έρθει μία ζωντανά.
- **Καμπανάκι** στη μπάρα, δίπλα στον λογαριασμό: αριθμός (9+ από 10), και με κλικ οι 10 πιο πρόσφατες.
- `/notifications`: όλες, 20 τη φορά με «Περισσότερες», διακόπτης «Μόνο αδιάβαστες».
- Κάθε ειδοποίηση: η φωτογραφία του υποψηφίου (για την εταιρεία) ή το λογότυπο της εταιρείας (για τον υποψήφιο),
  ένα εικονίδιο του γεγονότος πάνω της, το κείμενο, η ώρα (ή η ημερομηνία) και μια τελεία όσο είναι αδιάβαστη.
  Με κλικ γίνεται διαβασμένη και ανοίγει την αίτηση, ή την αγγελία όταν αφορά όλη την αγγελία.

**Tests**
- Backend: `NotificationIntegrationTest` (όλη η διαδρομή μιας αίτησης ως την κάλυψη, ανάγνωση μίας / όλων, μόνο οι
  δικές σου, όριο σελίδας, 403 για τον admin), `ApplicationServiceTest` (ποιο γεγονός, με ποια σειρά).
- Frontend: `notification-center.service`, `notification-menu`, `notification-panel`, `chat-events.service`.
- Postman: φάκελος 16.

## 30. Ειδοποιήσεις με email

Αίτημα χρήστη 16/12: email σε κάθε νέα αίτηση, αλλαγή κατάστασης και νέο μήνυμα, **χωρίς** να έρχονται και email
όταν ο χρήστης είναι μέσα στην εφαρμογή και τα βλέπει.

**Αποφάσεις του χρήστη**
- Το email φεύγει **5 λεπτά** μετά το γεγονός, μόνο αν είναι ακόμη αδιάβαστο **και** ο χρήστης δεν έχει ανοιχτή
  την εφαρμογή εκείνη τη στιγμή. Αλλιώς δεν φεύγει τίποτα, ούτε αργότερα.
- **Μαζεμένα:** όσες ειδοποιήσεις (§29) έπεσαν μαζί πάνε σε ένα email με λίστα. Για τα μηνύματα, ένα email ανά
  συνομιλία, και ξανά μόνο αφού τη διαβάσει.
- **Διακόπτης** «Ειδοποιήσεις με email» στον λογαριασμό, ανοιχτός από προεπιλογή. Κάθε email έχει σύνδεσμο προς
  τον λογαριασμό για να τα σταματήσει.
- Στη **γλώσσα του χρήστη**.

**Βάση (`V34`)**
- `user_details.language_id` (λίστα `LANGUAGE`: `LANG_EL` / `LANG_EN`, κενό = αγγλικά) και
  `user_details.email_notifications` (1 από προεπιλογή). Το V34 την είχε βάλει ως `CHAR(2)` με `CHECK (… IN ('el', 'en'))`,
  που ο κανόνας της βάσης δεν επιτρέπει (`CHECK_WITH_TEXT_LIST`)· το `V36` την έκανε λίστα, με έλεγχο λίστας στους
  triggers, όπως κάθε άλλη (απόφαση χρήστη 16/12). Το API μιλά ακόμη με `el` / `en`.
- `notifications.mail_checked_at`: πότε κρίθηκε η ειδοποίηση για email, είτε έφυγε είτε όχι, ώστε να κρίνεται μία φορά.
- `conversation_participants.mail_checked_at` (ως πού κρίθηκαν τα μηνύματα) και `mailed_at` (πότε έφυγε το
  τελευταίο email της συνομιλίας· το επόμενο μόνο όταν `last_read_at` είναι μετά από αυτό).

**Πώς δουλεύει** (`EmailNotifier`)
- Μια εργασία τρέχει κάθε λεπτό και κρίνει ό,τι έγινε πριν από 5 λεπτά (`app.mail.notify-delay`,
  `app.mail.notify-every`).
- «Μέσα στην εφαρμογή» = έστω μία ανοιχτή καρτέλα, δηλαδή σύνδεση στο `GET /api/events` (§28).
- Ειδοποιήσεις: για κάθε παραλήπτη με αδιάβαστη ειδοποίηση παλιότερη των 5 λεπτών, μπαίνουν στο ίδιο email όλες
  όσες δεν έχουν κριθεί, και οι νεότερες, ώστε μια σειρά από αιτήσεις να φέρει ένα email. Έως 10 γραμμές και
  «και άλλα N». Τα κείμενα είναι ίδια με της οθόνης.
- Μηνύματα: ένα email ανά συνομιλία με τα αδιάβαστα μηνύματα του άλλου (έως 200 χαρακτήρες το καθένα, ή το όνομα
  του αρχείου). Η σίγαση (§28) σημαίνει και κανένα email.
- Κάθε παραλήπτης κρίνεται στη δική του συναλλαγή, και το email φεύγει μετά το commit της: ένα λάθος σε έναν δεν
  σταματά τους άλλους, και ένα email δεν φεύγει δύο φορές. Αν αποτύχει η αποστολή, γράφεται στο log και δεν
  ξαναδοκιμάζεται.
- Χωρίς email: ανενεργός ή διαγραμμένος λογαριασμός, κλειστός διακόπτης, ο admin.
- Η γλώσσα: η οθόνη τη στέλνει μόνη της (`PUT /api/account/preferences`) όταν συνδέεται κάποιος και όταν την
  αλλάζει. Όποιος δεν έχει συνδεθεί από τότε παίρνει αγγλικά.
- Στα tests η εργασία δεν τρέχει μόνη της (`src/test/resources/config/application.properties`)· τα tests την
  καλούν με αναμονή 0.

**Tests**
- Backend: `EmailNotifierIntegrationTest` (μαζεμένα, μία φορά, διαβασμένο, ανοιχτή καρτέλα, διακόπτης, γλώσσα,
  ένα ανά συνομιλία ως την ανάγνωση, σίγαση).
- Frontend: `language-sync.service`, `account`.
- Postman: φάκελος 17.

## 31. Τουλάχιστον ένας Head of HR, και ταυτόχρονα

Βρέθηκε στο πέρασμα της βάσης (16/12). Ο κανόνας «κάθε εταιρεία κρατά τουλάχιστον έναν ενεργό Head of HR» ζει στον
κώδικα (`UserService.ensureAnotherActiveHr`): ελέγχει «υπάρχει άλλος;» και μετά αλλάζει τη σημαία.

**Το πρόβλημα.** Η Α και ο Β είναι οι δύο Head of HR. Την ίδια στιγμή η Α αφαιρεί το δικαίωμα από τον Β και ο Β από
την Α. Η κάθε συναλλαγή βλέπει τον άλλον ακόμη ως Head of HR, περνούν και οι δύο, και η εταιρεία μένει χωρίς
κανέναν. Το ίδιο με απενεργοποίηση λογαριασμού από τον admin, που περνά από τον ίδιο έλεγχο.

**Η λύση (`V35`, απόφαση χρήστη).** Ίδιος μηχανισμός με τις αγγελίες (docs/01 §3.6):
- νέα στήλη `companies.version` και `@Version` στο `Company`·
- ο έλεγχος κλειδώνει πρώτα την εταιρεία με `entityManager.lock(company, OPTIMISTIC_FORCE_INCREMENT)`. Ρητό lock, όχι
  query με `@Lock`: η εταιρεία είναι ήδη φορτωμένη από τον έλεγχο δικαιωμάτων, και τότε το query δεν ανεβάζει
  την έκδοση (το έδειξε το test). Έτσι
  η έκδοσή της ανεβαίνει στο commit, οπότε από δύο ταυτόχρονες αφαιρέσεις η δεύτερη αποτυγχάνει με **409**
  `CONCURRENT_CHANGE`. Ξαναδοκιμάζοντας, βλέπει ότι έμεινε ένας και παίρνει το κανονικό μήνυμα του κανόνα.

**Παράπλευρα**
- Δύο ταυτόχρονες αποθηκεύσεις του προφίλ της εταιρείας δεν σβήνουν πια σιωπηλά η μία την άλλη: η δεύτερη παίρνει 409.
- Η αύξηση της έκδοσης είναι UPDATE μόνο του `version`· ο trigger γράφει `updated` με `updated_by = 0` (System),
  όπως ήδη στις αγγελίες.

**Tests:** `ConcurrentHeadOfHrTest` (δύο αφαιρέσεις μαζί → μία περνά, η άλλη 409, μένει ένας· μία μετά την άλλη →
ο τελευταίος μένει).
