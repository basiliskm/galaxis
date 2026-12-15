package gr.aueb.cf.galaxis.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserJobCategoriesTest {

    private final CodeListValue fullTime = new CodeListValue(CodeLists.EMPLOYMENT_STATUS, "EMP_FULL_TIME", "Full-time", 10);
    private final CodeListValue backend = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_BACKEND", "Backend", 10);
    private final CodeListValue frontend = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_FRONTEND", "Frontend", 20);
    private final CodeListValue mobile = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_MOBILE", "Mobile", 40);
    private final CodeListValue devops = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_DEVOPS_CLOUD", "DevOps & Cloud", 60);

    private final User maria = new User("maria", "maria@example.com", "x", "Maria", "P", Role.CANDIDATE);

    @Test
    void upToThreeSpecialtiesInTheOrderOfTheList() {
        maria.changeProfile(fullTime, List.of(mobile, backend, frontend));

        assertThat(maria.getJobCategories()).containsExactly(backend, frontend, mobile);
        assertThat(maria.getEmploymentStatus()).isSameAs(fullTime);
    }

    @Test
    void theSameSpecialtyTwiceCountsOnce() {
        maria.changeProfile(fullTime, List.of(backend, backend));

        assertThat(maria.getJobCategories()).containsExactly(backend);
    }

    @Test
    void moreThanThreeAreRefused() {
        assertThatThrownBy(() -> maria.changeProfile(fullTime, List.of(backend, frontend, mobile, devops)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(maria.getJobCategories()).isEmpty();
    }

    @Test
    void everythingInTheProfileIsOptional() {
        maria.changeProfile(fullTime, List.of(backend));

        maria.changeProfile(null, List.of());

        assertThat(maria.getJobCategories()).isEmpty();
        assertThat(maria.getEmploymentStatus()).isNull();
    }

    @Test
    void aUsernameThatIsTheEmailFollowsANewEmail() {
        User grace = new User("grace@gmail.com", "grace@gmail.com", "x", "Grace", "Hopper", Role.CANDIDATE);

        grace.changeEmail("Grace.Hopper@outlook.com");
        maria.changeEmail("maria.p@example.com");

        assertThat(grace.getUsername()).isEqualTo("grace.hopper@outlook.com");
        assertThat(maria.getUsername()).isEqualTo("maria");
    }

    @Test
    void aValueOfAnotherListIsRefused() {
        assertThatThrownBy(() -> maria.changeProfile(fullTime, List.of(backend, fullTime)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JOB_CATEGORY");
    }

    @Test
    void aChangeKeepsTheSpecialtiesThatStay() {
        maria.changeProfile(fullTime, List.of(backend, frontend));
        UserJobCategory kept = rowOf(backend);

        maria.changeProfile(fullTime, List.of(backend, mobile));

        assertThat(maria.getJobCategories()).containsExactly(backend, mobile);
        // Η ίδια γραμμή, όχι νέα: το audit της μένει όπως ήταν.
        assertThat(rowOf(backend)).isSameAs(kept);
    }

    @SuppressWarnings("unchecked")
    private UserJobCategory rowOf(CodeListValue category) {
        var rows = (java.util.Set<UserJobCategory>) org.springframework.test.util.ReflectionTestUtils
                .getField(maria, "jobCategories");
        return rows.stream().filter(row -> row.getJobCategory().equals(category)).findFirst().orElseThrow();
    }
}
