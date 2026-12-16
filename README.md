# GalAxis · Find Your Career Universe

Final project for **Coding Factory 10** (AUEB).

GalAxis is a job board with a hiring pipeline:

- companies publish job postings;
- candidates apply with their CV;
- every application moves through screening, interview rounds and an offer, with a full history the candidate can follow;
- when the openings are filled, the posting closes and the remaining candidates are told automatically.

It is a Spring Boot REST API with an Angular frontend. The full design is in [docs/01-domain-model.md](docs/01-domain-model.md).

The project was called HireFlow until 8 December 2026.

> Status: **in progress**. The backend covers the whole hiring flow: accounts and roles, companies, the job catalogue, applications with CVs, screening, interview rounds, offers and the automatic closing of a filled posting. The frontend, in Greek and English, has login, registration, the catalogue, applying, the candidate's applications, for recruiters the whole life of a posting (create, edit, publish, close, and its pipeline), and an administration page. A Postman collection walks through the whole API. Still to come: the final clean-up (see §10 of the domain model).

## Architecture

```
frontend/  Angular 22 (standalone components, signals, Bootstrap)
   core/           auth (JWT, guards, interceptor), i18n, API errors
   pages/          one lazy-loaded route per screen
   shared/         interfaces and HTTP services
   │  HTTP / JSON
   ▼
backend/   Spring Boot 4 · Java 21
   api/            REST controllers          (HTTP in, DTOs out)
   service/        use cases, transactions   (rules across aggregates)
   repository/     Spring Data JPA
   specification/  catalogue filters as JPA Specifications
   security/       JWT filter, access rules per route, 401 / 403 responses
   authentication/ login, token issue, first admin
   model/          domain model (DDD)        (business rules live here)
   core/           errors, OpenAPI, auditing, clock
   │  JPA / Hibernate
   ▼
MySQL 8    schema owned by Flyway (db/migration), validated by Hibernate
```

### Domain model

- **JobPosting** belongs to a **company**, not to the recruiter who wrote it. Every recruiter of the company can manage it, and the company keeps its postings when someone leaves.
  - States: `DRAFT → OPEN → FILLED` (automatic) or `CLOSED`.
  - Its openings can never drop below the hires plus the open offers.
- **Application** is the main aggregate. It holds its status history and its interview rounds.
  - Every status change goes through a method of `Application` (`screen`, `scheduleInterview`, `makeOffer`, `acceptOffer`, `declineOffer`, `reject`, `withdraw`).
  - That method checks two things: that the move is allowed by `ApplicationStatus`, and that the actor is the right person (the candidate, or a recruiter of the hiring company).
  - One application per posting and candidate, for ever. The database enforces it too, with a unique key.
- **User** has exactly one role: `CANDIDATE`, `RECRUITER` or `ADMIN`. A recruiter is linked to one company through `RecruiterProfile`.
- **Technologies** (languages, frameworks, databases, tools) come from a value list, each in a group. A candidate knows each at a level from 1 to 10; a company works with them; a posting asks for them, with an optional lowest level (1 to 10). The catalogue finds the postings that ask for any of the chosen ones, and both sides see which technologies match. Details: [docs/02 §19](docs/02-identity-and-audit.md).

Application states:

```
            screen           scheduleInterview        makeOffer           acceptOffer
SUBMITTED ────────► SCREENING ────────────────► INTERVIEW ────────► OFFERED ────────► HIRED
    │                                ▲           │   ▲                  │
    └──── scheduleInterview ─────────┘           └───┘                  │ declineOffer
                                              next round                ▼
                                                                     DECLINED
SUBMITTED / SCREENING / INTERVIEW / OFFERED ── reject   (company)   ──► REJECTED
SUBMITTED / SCREENING / INTERVIEW           ── withdraw (candidate) ──► WITHDRAWN
```

Errors map to HTTP status codes in `core/ErrorHandler`:

| Code | Meaning |
| --- | --- |
| 400 | invalid argument; for invalid fields, `errors` lists a message per field |
| 401 | not logged in, wrong password, expired or invalid token, deactivated account |
| 403 | wrong role for the route, or wrong actor (for example a recruiter of another company) |
| 404 | not found, or not visible to you |
| 409 | conflict or invalid state, including two people changing the same posting at once |

### Authentication

- Sign-up takes three calls, and the account is created only at the last one:
  1. `POST /api/auth/register/code` checks the details (a username, an email, the name, an employment status and a specialty from the code lists, a date of birth of someone 18 or older, a city, and 1 to 20 technologies with a level from 1 to 10 each) and emails a 5-digit code.
  2. `POST /api/auth/verifications/{verificationId}` takes the code and returns a one-time token.
  3. `POST /api/auth/register` takes the same details, the password twice and the token, and creates a **candidate** account. A PDF CV can come along: then the call is multipart, with the same JSON in the part `data` and the PDF in the part `cv`.
- **Employers** sign up the same way at `POST /api/auth/register/employer/code` and `POST /api/auth/register/employer`, with the company, its tax number (AFM, 9 digits with a check digit), a city and a website. The company is active at once and its employer becomes its **Head of HR**. A company is registered once: the same tax number again is refused, and the Head of HR creates the other recruiters (with an initial password) and gives or takes the Head of HR right; every company keeps at least one active Head of HR. Details: [docs/02 §14](docs/02-identity-and-audit.md).
- **Forgotten password:** `POST /api/auth/password-reset/code`, the same verification, then `POST /api/auth/password-reset` with the new password. Every email gets the same answer, so the API does not reveal which accounts exist. The new password ends every older token.
- An email code is stored only as a BCrypt hash. It is valid for 10 minutes and allows 5 wrong tries. A new code can be asked after 60 seconds, at most 5 per hour. Details: [docs/02 §12](docs/02-identity-and-audit.md).
- `POST /api/auth/login` takes `{username, password}`, where `username` may also be the email. It returns a JWT, valid for 3 hours, with the claims `sub` (the user's uuid), `userId` and `roles`.
  - Send it as `Authorization: Bearer <token>`.
  - In Swagger, use the **Authorize** button.
  - Passwords are stored as BCrypt hashes.
  - A wrong password, an unknown user and a temporarily locked account all get the same `INVALID_CREDENTIALS`. Five failures in a row lock the login for 15 minutes.
- `POST /api/auth/logout` ends every token of the user issued before it; an old token then gets `401 TOKEN_REVOKED`.
- **Login with Google or GitHub.** The buttons appear only for the providers that have a client id and secret in `.env` (`GET /api/auth/providers`).
  - The browser goes to `/api/auth/oauth2/authorization/{google|github}`, then to the provider, and comes back to the screen `/oauth` with a one-time ticket.
  - The screen trades it at `POST /api/auth/oauth/ticket`. A known account gets the usual JWT. A verified email that is already registered is linked on its own.
  - A new email becomes a candidate at once, with the email as username, and is logged in: the candidate profile is optional.
  - From the employer sign-up, or without a last name from the provider, it goes to the sign-up form instead, with the email filled in and locked. There is no email code and no password: `POST /api/auth/register` takes `identityToken` in place of `verificationToken`.
  - Every new account gets a profile picture on its own: the one of Google or GitHub, otherwise Gravatar (the server sends only the SHA-256 of the email; `PROFILE_PHOTOS=false` turns it off). Details: [docs/02 §25](docs/02-identity-and-audit.md).
  - The tokens of Google and GitHub are never stored. Setup of the two OAuth apps: [docs/02 §23](docs/02-identity-and-audit.md).
- Every signup, login (successful or not), logout and password reset is written to `user_log`, with the IP and the browser.
- An admin creates companies (`POST /api/companies`) and then recruiters for them (`POST /api/users/recruiters`).
- **Standing accounts for development:** every new database gets the admin `admin` (admin@galaxis.local) and the candidates `basiliskm` and `stef`, all with the password `Admin12345!`. Five demo companies (Nebula Labs, Orbit Pay, Comet Health, Pulsar Games, Quasar Cloud) come with them, each with a Head of HR (`nebula`, `orbitpay`, `comethealth`, `pulsar`, `quasar`, same password) and 20 open jobs between them, so the job list is never empty. Accounts and companies that already exist are never changed. On a real deployment, set `STANDING_USERS=false`: the first admin then comes from `ADMIN_USERNAME` (default `admin`), `ADMIN_EMAIL` and `ADMIN_PASSWORD`, only if no admin exists yet.
- Every table records who created and last changed each row (`created_by`, `updated_by`); writes without a logged-in user are signed by the system user (id 0). Details: [docs/02-identity-and-audit.md](docs/02-identity-and-audit.md).

Access is checked at two levels:

1. **Per route**, in `SecurityConfiguration`: which role may call which URL.
2. **In the domain**, for questions no route rule can answer, such as "do you belong to the company of *this* posting?".

### Endpoints

| Endpoint | Who |
| --- | --- |
| `GET /api/categories`, `GET /api/companies`, `GET /api/code-lists/{code}` | everyone, without login |
| `POST /api/categories`, `POST /api/companies` | admins |
| `GET /api/users` (`?role=`, `?q=` for name, username or email), `POST /api/users/recruiters`, `PUT /api/users/{uuid}/activate`, `/deactivate` | admins |
| `DELETE /api/users/{uuid}` (only a deactivated account: its personal data and files are erased; its applications stay with the companies, closed and without name or CV, and its job postings stay with the company as "Deleted user") | admins |
| `PUT`, `DELETE /api/users/{uuid}/admin` (the administrator right next to the user type; never your own) | admins |
| `GET /api/companies/{id}` (profile and open jobs) | everyone |
| `PUT /api/companies/{id}` | the company's recruiters, or admins (only admins change an existing tax number) |
| `PUT`, `DELETE /api/companies/{id}/logo` (PNG, JPEG or WebP, up to 2 MB) | the company's recruiters, or admins |
| `GET /api/companies/{id}/recruiters` (name, email, registration date, Head of HR) | the company's recruiters, or admins |
| `POST /api/companies/{id}/recruiters`, `PUT` / `DELETE /api/companies/{id}/recruiters/{uuid}/hr` | the company's Head of HR, or admins |
| `PUT /api/account` (name; a candidate also the employment status, 1 to 3 specialties and an optional GitHub username) | the logged-in user |
| `PUT /api/account/password` (with the current one, except for the first password of a Google / GitHub account; logs out the other sessions and returns a new token) | the logged-in user |
| `POST /api/account/email/code`, then `PUT /api/account/email` (a code sent to the new email) | the logged-in user |
| `PUT`, `DELETE /api/account/avatar` (PNG, JPEG or WebP, up to 2 MB) | the logged-in user, any role; without a photo the app shows an astronaut of the account |
| `PUT` (multipart `file`), `GET`, `DELETE /api/account/cv` (the CV of the account, PDF up to 5 MB) | candidates |
| `GET /api/images/{name}` (a logo or profile picture) | everyone |
| `GET /api/jobs` (filters `q`, `cityId`, `withSalary`, `status`, `mine`, and repeatable `categoryId`, `technologyId`, `companyId`, `sectorId`, `workMode`, `employmentType`, `experienceLevel`; paging; `sort` by `createdAt`, `title`, `salaryMax` or `applicationDeadline`, empty values last) | everyone logged in |
| `GET /api/jobs/{uuid}` (for a candidate, with their own application if there is one) | everyone logged in |
| `POST /api/jobs`, `PUT /api/jobs/{uuid}`, `DELETE /api/jobs/{uuid}` (drafts only) | recruiters, on their company's postings |
| `POST /api/jobs/{uuid}/publish` | recruiters, on their company's postings |
| `POST /api/jobs/{uuid}/close` | recruiters of the company, or admins |
| `POST /api/jobs/{uuid}/applications` (multipart: optional `cv` PDF up to 5 MB, without it a copy of the account CV; optional `coverLetter`) | candidates |
| `GET /api/applications/mine` | candidates |
| `GET /api/jobs/{uuid}/applications` (filter `status`), `GET /api/jobs/{uuid}/stats` | recruiters of the company |
| `GET /api/applications/{uuid}` (history, interviews, the actions available to you), `GET /api/applications/{uuid}/cv` | the candidate, or recruiters of the company |
| `POST /api/applications/{uuid}/screen`, `/interviews`, `/offer`, `/reject` | recruiters of the company |
| `POST /api/applications/{uuid}/withdraw`, `/accept-offer`, `/decline-offer` | the candidate of the application |
| `GET /api/salary/rates`, `GET /api/salary/calculate` (gross ↔ net, per month or per year, 12 or 14 salaries, children, age), `GET /api/salary/net` (`?gross=`, the "≈ net" of the job postings) | everyone, without login |
| `POST /api/conversations` (`{"applicationUuid": ...}`: a conversation with a candidate who applied to the company; the existing one if there is one) | recruiters of the company |
| `GET /api/conversations`, `GET /api/conversations/unread` (conversations with unread messages, not counting the muted ones), `GET /api/conversations/{uuid}`, `GET /api/conversations/{uuid}/messages` (`?before={id}`, 30 at a time) | the two people of the conversation |
| `POST /api/conversations/{uuid}/messages` (multipart: `body` up to 4000 characters and / or `file`: PDF, PNG, JPEG, WebP, Word or Excel up to 5 MB), `GET /api/conversations/{uuid}/messages/{id}/file` | the two people of the conversation |
| `POST /api/conversations/{uuid}/read`, `PUT /api/conversations/{uuid}/mute`, `DELETE /api/conversations/{uuid}` (for me only; once both have deleted it, its messages and files are gone) | the two people of the conversation |
| `GET /api/events` (`text/event-stream`: `message`, `read`, `changed`, and `notification` / `notifications` for the notification centre; the token in the `Authorization` header) | candidates and recruiters |
| `PUT /api/account/preferences` (`{"language": "el" | "en", "emailNotifications": true | false}`, both optional: the language of the emails, which the app sends by itself, and the switch of the email notifications) | the logged-in user |
| `GET /api/notifications` (`?unread=true`, `page`, `size` up to 50; the newest first), `GET /api/notifications/unread` (the number on the bell), `POST /api/notifications/{uuid}/read`, `POST /api/notifications/read` (all) | candidates and recruiters, their own only |
| `GET`, `POST /api/salary/years`, `GET`, `PUT /api/salary/years/{taxYear}`, `PUT` / `DELETE /api/salary/years/{taxYear}/active` (the tax scale and contributions of each year) | admins |

The action endpoints take an optional JSON body `{"comment": "..."}`, which goes into the application's history. A rejection needs a comment, because the candidate sees it.

The hiring pipeline:

```
SUBMITTED ──► SCREENING ──► INTERVIEW (one or more rounds) ──► OFFERED ──► HIRED
    │             │              │                               │
    └─────────────┴──────────────┴──► REJECTED / WITHDRAWN        └──► DECLINED / REJECTED
```

When the last opening is filled, the posting becomes `FILLED` and every other active application is rejected by the system with a reason, in the same transaction.

Who sees which postings:

| Role | Sees |
| --- | --- |
| Candidate | open postings, and the ones they applied to |
| Recruiter | open postings, and every posting of their company, drafts included |
| Admin | everything |

Who sees which applications and CVs:

| Role | Sees |
| --- | --- |
| Candidate | only their own |
| Recruiter | only the applications to their company's postings |
| Admin | none: admins manage accounts, not hiring |

A posting or application that someone may not see returns **404**, not 403, so its existence is not revealed.

### Why these choices

- **Flyway, with Hibernate set to `validate`.** The schema is versioned SQL that a reviewer can read. Hibernate only checks that the entities match the schema, so a typo in an entity fails at start-up instead of silently altering the database.
- **The token subject is the user's UUID, not the email.** A UUID never changes, and a JWT payload can be read by anyone who holds the token.
- **The user is reloaded on every request.** A deactivated account is locked out at once, without waiting for its token to expire.
- **The standing accounts come from code, not from a migration,** and only when they are missing. Their password is public, so `STANDING_USERS=false` turns them off on a real deployment. There the first admin comes from `.env`, and its password never enters the repository.
- **Visibility is added by the server, not chosen by the client.** The filters a user picks are combined with a visibility rule (`JobSpecification.visibleTo`) that is always applied. A screen that forgot to send a filter could therefore never show another company's drafts.
- **Rules inside the entities.** An `Application` cannot reach an invalid state from any service, test or future endpoint. The services only add the rules that need more than one aggregate, such as the number of free openings.
- **Optimistic locking on the posting.** Two recruiters making an offer for the last opening at the same moment: the posting is loaded with `OPTIMISTIC_FORCE_INCREMENT`, so the second transaction fails with 409 instead of creating two offers for one opening. The company is locked the same way when a Head of HR is removed or deactivated, so two such changes at once cannot leave it without one.
- **CVs on disk, never as static files.** A CV is written under `UPLOAD_DIR` with a random name, so the name a user typed never becomes a path. It is accepted only if its bytes start with `%PDF-`, whatever the browser claims, and it is downloaded only through a controller that checks who is asking. If the application is not committed, the file is deleted.
- **Live notifications with Server-Sent Events, not WebSockets.** The server only pushes (a new message, "seen", a change in the list) and the screen sends everything else with plain HTTP calls, so one stream in one direction is enough. The screen reads it with `fetch` rather than `EventSource`, so that the token travels in the header and never in the URL or the server logs. An event leaves only after the commit, and a logout or a deactivation closes the user's streams.
- **"Today" is the date in Greece.** Deadlines are dates without a time. The `Clock` bean uses `Europe/Athens`, so at 01:00 Greek time a deadline of yesterday has passed, even though UTC still says yesterday.

## Screens

| Route | Who | What |
| --- | --- | --- |
| `/` | everyone | categories and companies hiring; for candidates and recruiters, a notification panel at the top with what is new: new applications, status changes, answers of the candidate, filled job postings |
| `/notifications` | candidate, recruiter | every notification, the newest first, with "Unread only" and "Mark all as read". The bell in the navbar shows the unread ones and the most recent; a notification opens its application or job posting and becomes read. New ones arrive live. What is still unread 5 minutes later, while the user is not in the app, also arrives by email: the notifications that came together in one email, and one per conversation until it is read. "Email notifications" in the account turns them off |
| `/login`, `/register`, `/forgot-password` | visitors | log in; sign up as a candidate or an employer, with the email code in a popup; set a new password |
| `/jobs` | logged in | the catalogue: search, filters (also by technology, or by the candidate's own) and paging, kept in the URL so a search can be shared |
| `/jobs/:uuid` | logged in | the posting. A candidate applies with a PDF or sees their application. A recruiter of the company publishes, closes or deletes it, and sees its statistics and its applications per stage |
| `/jobs/new`, `/jobs/:uuid/edit` | recruiter | the posting form. A new posting is a draft until it is published; the openings cannot drop below the hires and open offers |
| `/applications/mine` | candidate | my applications and where each one stands |
| `/applications/:uuid` | candidate, recruiter | the application: history, interviews, CV, and only the actions the server says are allowed now |
| `/account` | logged in | my account: photo, name, a candidate's employment status, specialties, date of birth, city and technologies, email (with a code to the new address) and password |
| `/salary` | everyone | the salary calculator: gross to net and back, with the breakdown of contributions and tax and the cost to the employer. Job postings show "≈ net per month" with a link here |
| `/companies/:id`, `/companies/:id/edit` | everyone / its employers and admins | the company page: description, mission, size, sectors, head office and offices, contact details and open jobs; and its editing |
| `/messages`, `/messages/:uuid` | candidate, recruiter | conversations in the style of a messenger: the list on the left (unread in bold, muted with a bell), the conversation on the right with my messages in blue, emoji (a message of one to three emoji alone shows large), read receipts as in Messenger (the small photo of the other person under the last message they read, a tick while unread, live and in the list too), files that open in the app (PDF, images) or download (Word, Excel), mute and delete. A recruiter starts one with "Message" on an application; the candidate answers. As in Messenger, a round messages button at the bottom right of every page opens a drawer with the conversations, and each one opens in a chat window beside it: up to three windows side by side, the rest as round chat heads with their new messages. A new message opens its window without taking the focus, and the button counts the conversations with unread messages |
| `/admin` | admin | accounts per role and by search, with the administrator right, activate / deactivate and delete (only once deactivated) as icon actions (never your own), new recruiters for a company, companies and categories, and the rates of the salary calculator per year (a year is used only once the admin activates it). No applications: admins manage accounts, not hiring |

- **The buttons come from the server.** Every application carries `availableActions` for the side asking. The screen never repeats the state machine, so it cannot offer a move the backend would refuse.
- **The token stays on our API.** The interceptor adds it only to requests for `/api`. A `401` with a token means the session ended: the user is logged out and sent to the login page, then back to the page where they were.
- **The guards are for convenience, not security.** They hide screens a role cannot use; the server checks every request anyway.

### Greek and English

The language is switched from the navbar, at once and without a reload, and the choice is remembered. Dates and amounts follow the language (`31 Ιαν 2027`, `30.000 €`), always in the Greek time zone.

- **The backend does not translate.** Every error has a stable code (`ApplicationAlreadyExists`, `INVALID_CREDENTIALS`) and the frontend shows the text for that code. A code without a translation falls back to the backend's description, so no information is lost.
- **A small service instead of a library.** The texts are two TypeScript objects. The Greek one must have every key of the English one, so a missing translation fails the build, not the screen. The language is a signal, so a switch re-renders every text in place. A library such as Transloco would add runtime loading of JSON files that this app does not need.

## Requirements

| Tool | Version |
| --- | --- |
| JDK | 21 |
| Node.js | 22+ |
| Docker | for MySQL, Mailpit and the integration tests, or for the whole app |

## Run with Docker

The whole app in containers, with no JDK or Node on the machine:

1. Copy `.env.example` to `.env` and fill in the two MySQL passwords and `JWT_SECRET_KEY` (see below).
2. Start it:

   ```bash
   docker compose --profile app up -d --build
   ```

| | |
| --- | --- |
| App | http://localhost:4200 |
| API, Swagger UI | http://localhost:8080, http://localhost:8080/swagger-ui.html |
| Emails (Mailpit) | http://localhost:8025 |

- Four containers: MySQL, Mailpit, the backend (`backend/Dockerfile`, a Spring Boot jar on Corretto 21) and the frontend (`frontend/Dockerfile`, the Angular build served by nginx).
- nginx serves the screens and forwards `/api` to the backend, so the browser sees one host and needs no CORS ([frontend/nginx.conf](frontend/nginx.conf)).
- The CVs and logos live in the volume `galaxis-uploads`, the database in `galaxis-mysql-data`. Both survive `docker compose down`.
- In the containers the backend uses the compose MySQL and Mailpit, whatever `MYSQL_HOST` and `MAIL_HOST` say in `.env`. For real emails set `DOCKER_MAIL_HOST` and `DOCKER_MAIL_PORT`.
- It uses the ports of local development (4200, 8080), so stop `ng serve` and the backend of the IDE first.
- The frontend starts only once the backend answers (Flyway and the start-up checks take about 20 seconds).
- After a code change, the same command rebuilds what changed.

## Run locally

1. **Configuration.** Copy `.env.example` to `.env` and fill in the empty values. Both docker compose and the backend read this file.
   - The two MySQL passwords.
   - `JWT_SECRET_KEY`: for example `openssl rand -base64 48`. The backend does not start without it.
   - `ADMIN_PASSWORD`: the password of the first admin when the standing accounts are off (`STANDING_USERS=false`).
   - `UPLOAD_DIR` (optional): where CVs are stored. The default is `backend/uploads`, which git ignores.

2. **Database:**

   ```bash
   docker compose up -d
   ```

   Without `--profile app`, compose starts only MySQL and Mailpit.

   MySQL runs on `localhost:3307`. Flyway creates the schema on the first backend start.

   Mailpit catches every email the backend sends: the sign-up and password codes are at http://localhost:8025. To send real emails, set the `MAIL_*` values in `.env` (there is an example in `.env.example`).

3. **Backend** (http://localhost:8080):

   ```bash
   cd backend
   ./gradlew bootRun
   ```

   - Swagger UI: http://localhost:8080/swagger-ui.html
   - OpenAPI JSON: http://localhost:8080/v3/api-docs

4. **Frontend** (http://localhost:4200):

   ```bash
   cd frontend
   npm install
   npm start
   ```

## Tests

```bash
cd backend && ./gradlew test      # domain unit tests, web slice tests, MySQL tests via Testcontainers
cd frontend && npx ng test --watch=false   # unit and component tests (Vitest)
```

The repository tests start a real MySQL with Testcontainers. Without Docker they are skipped, not failed.

## Postman

[postman/](postman/) holds a collection of 167 requests that walks through the whole API in order: the admin creates a company and a recruiter, a candidate signs up with the code from the email, the recruiter publishes a job, the candidate applies with [sample-cv.pdf](postman/sample-cv.pdf), and the application goes through screening, an interview and an offer until the job is filled. Then a folder checks what each role may not do (401, 403, 404), and the last two log out and set a new password. The last folders edit the value lists, sign up an employer who becomes the Head of HR of the new company and adds a recruiter, edit that company's page with a logo ([sample-logo.png](postman/sample-logo.png)), change the employer's own account, and let the admin find the employer and give and take back the administrator right. Then the salary calculator is used without login, with checks on who may see and change its rates. A folder checks the API around the login with Google or GitHub; the round trip to the provider itself needs a browser. Then the recruiter writes to the candidate, with a PDF, and the candidate reads, answers, mutes and deletes the conversation. Then the notification centre of both: what the hiring of folder 4 told each side, one notification read and then all. The last one sets the language of the emails and turns the email notifications off and on again; the emails themselves leave 5 minutes later and are not part of the collection. The email codes are read from Mailpit, so it must be running (`docker compose up -d`).

1. Import `GalAxis.postman_collection.json` and `GalAxis.local.postman_environment.json`, and choose the **GalAxis local** environment.
2. The environment already holds the standing admin (`admin@galaxis.local`, `Admin12345!`). With `STANDING_USERS=false`, set `adminEmail` and `adminPassword` to `ADMIN_EMAIL` and `ADMIN_PASSWORD` of `.env`.
3. Run the collection. Every run uses new emails and names, so it can run again on the same database.

Each request saves what the next ones need (tokens, UUIDs) and tests its status code and key fields. The collection is generated by [postman/collection.py](postman/collection.py), which can also run the same steps against the local backend:

```bash
python postman/collection.py verify   # logs in as the standing admin (or the admin of .env) and never prints the password
```

## Build for deployment

```bash
cd backend && ./gradlew bootJar            # backend/build/libs/galaxis-*.jar
cd frontend && npx ng build                # frontend/dist/galaxis-frontend/browser
```

- Run the jar with `java -jar`, using the same variables as `.env`.
- In production the frontend calls `/api` on the same host, so a reverse proxy should serve the static files and forward `/api` to the backend. The Docker images above do exactly this; [frontend/nginx.conf](frontend/nginx.conf) is a working example.
