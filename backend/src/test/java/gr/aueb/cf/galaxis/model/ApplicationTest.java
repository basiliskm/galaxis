package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationTest {
    private static final CodeListValue ATHENS = new CodeListValue(CodeLists.CITY, "CITY_ATHENS", "Athens", 10);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);
    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");
    private static final StoredFile CV = new StoredFile("cv.pdf", "application/pdf", 120_000, "2026/12/abc.pdf");

    private final Company acme = new Company("Acme", null, null);
    private final RecruiterProfile anna = new RecruiterProfile(
            new User("anna", "anna@acme.example", "x", "Anna", "R", Role.RECRUITER), acme, false);
    private final RecruiterProfile george = new RecruiterProfile(
            new User("george", "george@globex.example", "x", "George", "R", Role.RECRUITER), new Company("Globex", null, null), false);
    private final User maria = new User("maria", "maria@example.com", "x", "Maria", "Papadopoulou", Role.CANDIDATE);
    private final User eleni = new User("eleni", "eleni@example.com", "x", "Eleni", "M", Role.CANDIDATE);

    private JobPosting openPosting(int openings) throws Exception {
        JobPosting posting = JobPosting.create(anna, new JobPostingDetails("Java developer", "D",
                new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_BACKEND", "Backend", 10), ATHENS, WorkMode.HYBRID, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, openings, null));
        posting.publish(anna, TODAY);
        return posting;
    }

    private Application submitted() throws Exception {
        return Application.apply(maria, openPosting(1), CV, "I would love to join", TODAY);
    }

    private Application inInterview() throws Exception {
        Application application = submitted();
        application.scheduleInterview(anna, NOW.plus(Duration.ofDays(2)), "Room 2", null, NOW);
        return application;
    }

    private Application offered() throws Exception {
        Application application = inInterview();
        application.makeOffer(anna, 0, 0, "Welcome aboard");
        return application;
    }

    // αίτηση

    @Test
    void applyingStartsTheHistory() throws Exception {
        Application application = submitted();

        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
        assertThat(application.getCompany()).isEqualTo(acme);
        assertThat(application.getCv().fileName()).isEqualTo("cv.pdf");
        List<ApplicationStatusChange> history = application.getStatusChanges();
        assertThat(history).hasSize(1);
        assertThat(history.getFirst().getFromStatus()).isNull();
        assertThat(history.getFirst().getToStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
        assertThat(history.getFirst().getChangedBy()).isEqualTo(maria);
    }

    @Test
    void onlyCandidatesCanApply() {
        assertThatThrownBy(() -> Application.apply(anna.getUser(), openPosting(1), CV, null, TODAY))
                .isInstanceOf(EntityNotAuthorizedException.class);
    }

    @Test
    void aDraftOrExpiredPostingDoesNotAcceptApplications() throws Exception {
        JobPosting draft = JobPosting.create(anna, new JobPostingDetails("Draft", "D", new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_BACKEND", "Backend", 10),
                null, WorkMode.REMOTE, EmploymentType.PART_TIME, ExperienceLevel.MID, null, null, 1, TODAY));
        JobPosting expired = openPosting(1);

        assertThatThrownBy(() -> Application.apply(maria, draft, CV, null, TODAY))
                .isInstanceOf(EntityInvalidStateException.class);
        assertThat(expired.isAcceptingApplications(TODAY)).isTrue();   // χωρίς προθεσμία δεν λήγει
    }

    @Test
    void theCvMustBeAPdfOfAtMostFiveMegabytes() {
        StoredFile word = new StoredFile("cv.docx", "application/msword", 1_000, "x.docx");
        StoredFile huge = new StoredFile("cv.pdf", "application/pdf", Application.MAX_CV_BYTES + 1, "x.pdf");

        assertThatThrownBy(() -> Application.apply(maria, openPosting(1), null, null, TODAY))
                .isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> Application.apply(maria, openPosting(1), word, null, TODAY))
                .isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> Application.apply(maria, openPosting(1), huge, null, TODAY))
                .isInstanceOf(EntityInvalidArgumentException.class);
    }

    // η εταιρεία

    @Test
    void theCoverLetterHasALimit() throws Exception {
        String longest = "x".repeat(Application.MAX_COVER_LETTER_LENGTH);
        assertThat(Application.apply(maria, openPosting(1), CV, longest, TODAY).getCoverLetter()).hasSize(5000);
        assertThatThrownBy(() -> Application.apply(maria, openPosting(1), CV, longest + "x", TODAY))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("5000");
    }

    @Test
    void onlyTheHiringCompanyMovesTheApplication() throws Exception {
        Application application = submitted();

        assertThatThrownBy(() -> application.screen(george, null)).isInstanceOf(EntityNotAuthorizedException.class);
        application.screen(anna, "Strong CV");
        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.SCREENING);
    }

    @Test
    void interviewsAreNumberedRoundsAndEachOneIsInTheHistory() throws Exception {
        Application application = submitted();

        application.scheduleInterview(anna, NOW.plus(Duration.ofDays(1)), "Room 2", null, NOW);
        application.scheduleInterview(anna, NOW.plus(Duration.ofDays(5)), "https://meet.example/abc", "With the CTO", NOW);

        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.INTERVIEW);
        assertThat(application.getInterviews()).extracting(Interview::getRoundNumber).containsExactly(1, 2);
        assertThat(application.getStatusChanges()).extracting(ApplicationStatusChange::getToStatus)
                .containsExactly(ApplicationStatus.SUBMITTED, ApplicationStatus.INTERVIEW, ApplicationStatus.INTERVIEW);
        assertThat(application.getStatusChanges()).extracting(ApplicationStatusChange::getComment).containsOnlyNulls();
    }

    @Test
    void anInterviewMustBeInTheFuture() throws Exception {
        Application application = submitted();

        assertThatThrownBy(() -> application.scheduleInterview(anna, NOW.minusSeconds(60), null, null, NOW))
                .isInstanceOf(EntityInvalidArgumentException.class);
        assertThat(application.getInterviews()).isEmpty();
    }

    @Test
    void thereAreNeverMoreOffersThanOpenings() throws Exception {
        Application application = inInterview();   // αγγελία με μία θέση

        assertThatThrownBy(() -> application.makeOffer(anna, 0, 1, null))
                .isInstanceOf(EntityInvalidStateException.class);
        application.makeOffer(anna, 0, 0, null);
        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.OFFERED);
    }

    @Test
    void anOfferNeedsAnInterviewFirst() throws Exception {
        Application application = submitted();

        assertThatThrownBy(() -> application.makeOffer(anna, 0, 0, null))
                .isInstanceOf(EntityInvalidStateException.class);
    }

    @Test
    void aRejectionTellsTheCandidateWhy() throws Exception {
        Application application = submitted();

        assertThatThrownBy(() -> application.reject(anna, " ")).isInstanceOf(EntityInvalidArgumentException.class);
        application.reject(anna, "We chose a candidate with more Kafka experience");
        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(application.isActive()).isFalse();
    }

    // ο υποψήφιος

    @Test
    void onlyTheCandidateAnswersAnOffer() throws Exception {
        Application application = offered();

        assertThatThrownBy(() -> application.acceptOffer(eleni, null)).isInstanceOf(EntityNotAuthorizedException.class);
        assertThatThrownBy(() -> application.acceptOffer(anna.getUser(), null))
                .isInstanceOf(EntityNotAuthorizedException.class);
        application.acceptOffer(maria, "Thank you!");
        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.HIRED);
    }

    @Test
    void afterAnOfferTheCandidateDeclinesInsteadOfWithdrawing() throws Exception {
        Application application = offered();

        assertThatThrownBy(() -> application.withdraw(maria, null)).isInstanceOf(EntityInvalidStateException.class);
        application.declineOffer(maria, "I accepted another offer");
        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.DECLINED);
    }

    @Test
    void aCandidateCanWithdrawBeforeAnOffer() throws Exception {
        Application application = inInterview();

        application.withdraw(maria, null);

        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.WITHDRAWN);
    }

    // αυτόματα

    @Test
    void theSystemRejectsWhatIsLeftWhenThePositionIsFilled() throws Exception {
        Application application = inInterview();

        application.rejectBecausePositionFilled();

        assertThat(application.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        ApplicationStatusChange last = application.getStatusChanges().getLast();
        assertThat(last.getChangedBy()).isNull();
        assertThat(last.getComment()).isNull();
    }

    @Test
    void aFinishedApplicationIsLeftAlone() throws Exception {
        Application hired = offered();
        hired.acceptOffer(maria, null);
        int historySize = hired.getStatusChanges().size();

        hired.rejectBecausePositionFilled();

        assertThat(hired.getStatus()).isEqualTo(ApplicationStatus.HIRED);
        assertThat(hired.getStatusChanges()).hasSize(historySize);
    }

    @Test
    void aDeletedCandidateWithdrawsAnOpenApplicationAndDeclinesAnOffer() throws Exception {
        Application open = inInterview();
        Application offer = offered();
        Application hired = offered();
        hired.acceptOffer(maria, null);

        open.closeBecauseCandidateDeleted();
        offer.closeBecauseCandidateDeleted();
        hired.closeBecauseCandidateDeleted();

        assertThat(open.getStatus()).isEqualTo(ApplicationStatus.WITHDRAWN);
        assertThat(open.getStatusChanges().getLast().getChangedBy()).isEqualTo(maria);
        assertThat(offer.getStatus()).isEqualTo(ApplicationStatus.DECLINED);
        assertThat(hired.getStatus()).isEqualTo(ApplicationStatus.HIRED);
    }
}
