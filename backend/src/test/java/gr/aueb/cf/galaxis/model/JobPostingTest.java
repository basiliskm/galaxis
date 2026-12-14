package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobPostingTest {
    private static final CodeListValue ATHENS = new CodeListValue(CodeLists.CITY, "CITY_ATHENS", "Athens", 10);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

    private final Company acme = new Company("Acme", null, null);
    private final Company globex = new Company("Globex", null, null);
    private final CodeListValue backend = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_BACKEND", "Backend", 10);

    private final RecruiterProfile anna = recruiter("anna@acme.example", acme);
    private final RecruiterProfile annasColleague = recruiter("petros@acme.example", acme);
    private final RecruiterProfile george = recruiter("george@globex.example", globex);
    private final User admin = new User("admin", "admin@galaxis.local", "x", "System", "Administrator", Role.ADMIN);

    private static RecruiterProfile recruiter(String email, Company company) {
        return new RecruiterProfile(new User(email.substring(0, email.indexOf('@')), email, "x", "R", "R", Role.RECRUITER), company, false);
    }

    private JobPostingDetails details(int openings, LocalDate deadline) {
        return new JobPostingDetails("Java developer", "Spring Boot and MySQL", backend, ATHENS,
                WorkMode.HYBRID, EmploymentType.FULL_TIME, ExperienceLevel.MID, 30_000, 40_000, openings, deadline);
    }

    private JobPosting draft(int openings) throws Exception {
        return JobPosting.create(anna, details(openings, TODAY.plusDays(30)));
    }

    private JobPosting open(int openings) throws Exception {
        JobPosting posting = draft(openings);
        posting.publish(anna, TODAY);
        return posting;
    }

    // δημιουργία

    @Test
    void aNewPostingIsADraftOfTheRecruitersCompany() throws Exception {
        JobPosting posting = draft(2);

        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.DRAFT);
        assertThat(posting.getCompany()).isEqualTo(acme);
        assertThat(posting.getAuthor()).isEqualTo(anna.getUser());
        assertThat(posting.isManagedBy(annasColleague)).isTrue();
        assertThat(posting.isManagedBy(george)).isFalse();
    }

    @Test
    void onlyARecruiterCanCreateAPosting() {
        RecruiterProfile notARecruiter = new RecruiterProfile(
                new User("maria", "maria@example.com", "x", "Maria", "P", Role.CANDIDATE), acme, false);

        assertThatThrownBy(() -> JobPosting.create(null, details(1, null)))
                .isInstanceOf(EntityNotAuthorizedException.class);
        assertThatThrownBy(() -> JobPosting.create(notARecruiter, details(1, null)))
                .isInstanceOf(EntityNotAuthorizedException.class);
    }

    @Test
    void theSalaryRangeMustBeInOrder() {
        JobPostingDetails reversed = new JobPostingDetails("Java developer", "D", backend, null,
                WorkMode.REMOTE, EmploymentType.FULL_TIME, ExperienceLevel.MID, 50_000, 40_000, 1, null);

        assertThatThrownBy(() -> JobPosting.create(anna, reversed))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("minimum salary");
    }

    @Test
    void aPostingNeedsAtLeastOneOpeningAndATitle() {
        JobPostingDetails noTitle = new JobPostingDetails(" ", "D", backend, null,
                WorkMode.REMOTE, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, null);

        assertThatThrownBy(() -> JobPosting.create(anna, details(0, null)))
                .isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> JobPosting.create(anna, noTitle))
                .isInstanceOf(EntityInvalidArgumentException.class);
    }

    @Test
    void aCityIsRequiredUnlessTheJobIsRemote() throws Exception {
        JobPostingDetails noCity = new JobPostingDetails("Java developer", "D", backend, null,
                WorkMode.HYBRID, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, null);
        JobPostingDetails notACity = new JobPostingDetails("Java developer", "D", backend, backend,
                WorkMode.HYBRID, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, null);
        JobPostingDetails remote = new JobPostingDetails("Java developer", "D", backend, null,
                WorkMode.REMOTE, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, null);

        assertThatThrownBy(() -> JobPosting.create(anna, noCity))
                .isInstanceOf(EntityInvalidArgumentException.class).hasMessageContaining("city");
        assertThatThrownBy(() -> JobPosting.create(anna, notACity)).isInstanceOf(EntityInvalidArgumentException.class);
        assertThat(JobPosting.create(anna, remote).getCity()).isNull();
        assertThat(draft(1).getCity()).isEqualTo(ATHENS);
    }

    @Test
    void theExperienceLevelIsRequired() {
        JobPostingDetails noLevel = new JobPostingDetails("Java developer", "D", backend, null,
                WorkMode.REMOTE, EmploymentType.FULL_TIME, null, null, null, 1, null);

        assertThatThrownBy(() -> JobPosting.create(anna, noLevel)).isInstanceOf(EntityInvalidArgumentException.class);
    }

    // δημοσίευση

    @Test
    void anyRecruiterOfTheCompanyCanPublish() throws Exception {
        JobPosting posting = draft(1);

        posting.publish(annasColleague, TODAY);

        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.OPEN);
    }

    @Test
    void aRecruiterOfAnotherCompanyCannotPublish() throws Exception {
        JobPosting posting = draft(1);

        assertThatThrownBy(() -> posting.publish(george, TODAY)).isInstanceOf(EntityNotAuthorizedException.class);
        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.DRAFT);
    }

    @Test
    void onlyADraftCanBePublished() throws Exception {
        JobPosting posting = open(1);

        assertThatThrownBy(() -> posting.publish(anna, TODAY)).isInstanceOf(EntityInvalidStateException.class);
    }

    @Test
    void aPostingWhoseDeadlineHasPassedCannotBePublished() throws Exception {
        JobPosting expired = JobPosting.create(anna, details(1, TODAY.minusDays(1)));
        JobPosting lastDay = JobPosting.create(anna, details(1, TODAY));

        assertThatThrownBy(() -> expired.publish(anna, TODAY)).isInstanceOf(EntityInvalidArgumentException.class);
        lastDay.publish(anna, TODAY);
        assertThat(lastDay.getStatus()).isEqualTo(JobPostingStatus.OPEN);
    }

    @Test
    void aPostingAcceptsApplicationsUntilTheEndOfTheDeadlineDay() throws Exception {
        JobPosting posting = open(1);
        LocalDate deadline = posting.getApplicationDeadline();

        assertThat(posting.isAcceptingApplications(deadline)).isTrue();
        assertThat(posting.isAcceptingApplications(deadline.plusDays(1))).isFalse();
        assertThat(draft(1).isAcceptingApplications(TODAY)).isFalse();
    }

    // αλλαγές και θέσεις

    @Test
    void openingsCannotDropBelowHiresAndOpenOffers() throws Exception {
        JobPosting posting = open(3);

        assertThatThrownBy(() -> posting.update(anna, details(1, null), 1, 1))
                .isInstanceOf(EntityInvalidArgumentException.class);

        posting.update(anna, details(2, null), 1, 1);
        assertThat(posting.getOpenings()).isEqualTo(2);
        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.OPEN);
    }

    @Test
    void loweringTheOpeningsToTheHiresFillsThePosting() throws Exception {
        JobPosting posting = open(2);

        posting.update(anna, details(1, null), 1, 0);

        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.FILLED);
    }

    @Test
    void aClosedPostingCannotBeChanged() throws Exception {
        JobPosting posting = open(1);
        posting.close(anna.getUser(), anna);

        assertThatThrownBy(() -> posting.update(anna, details(2, null), 0, 0))
                .isInstanceOf(EntityInvalidStateException.class);
    }

    @Test
    void refreshAvailabilityReportsTheMomentThePostingFills() throws Exception {
        JobPosting posting = open(2);

        assertThat(posting.refreshAvailability(1)).isFalse();
        assertThat(posting.refreshAvailability(2)).isTrue();
        assertThat(posting.getStatus()).isEqualTo(JobPostingStatus.FILLED);
        assertThat(posting.refreshAvailability(2)).isFalse();
    }

    // κλείσιμο και διαγραφή

    @Test
    void theCompanyOrAnAdminCanClose() throws Exception {
        JobPosting byRecruiter = open(1);
        JobPosting byAdmin = open(1);

        byRecruiter.close(annasColleague.getUser(), annasColleague);
        byAdmin.close(admin, null);

        assertThat(byRecruiter.getStatus()).isEqualTo(JobPostingStatus.CLOSED);
        assertThat(byAdmin.getStatus()).isEqualTo(JobPostingStatus.CLOSED);
    }

    @Test
    void aRecruiterOfAnotherCompanyCannotClose() throws Exception {
        JobPosting posting = open(1);

        assertThatThrownBy(() -> posting.close(george.getUser(), george))
                .isInstanceOf(EntityNotAuthorizedException.class);
    }

    @Test
    void onlyAnOpenPostingCanBeClosed() throws Exception {
        JobPosting posting = draft(1);

        assertThatThrownBy(() -> posting.close(admin, null)).isInstanceOf(EntityInvalidStateException.class);
    }

    @Test
    void onlyADraftCanBeDeleted() throws Exception {
        draft(1).ensureCanBeDeleted(anna);

        JobPosting published = open(1);
        assertThatThrownBy(() -> published.ensureCanBeDeleted(anna)).isInstanceOf(EntityInvalidStateException.class);
        assertThatThrownBy(() -> draft(1).ensureCanBeDeleted(george)).isInstanceOf(EntityNotAuthorizedException.class);
    }
}
