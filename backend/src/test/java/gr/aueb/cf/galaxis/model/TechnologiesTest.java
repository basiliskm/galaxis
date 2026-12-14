package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TechnologiesTest {
    private static final CodeListValue ATHENS = new CodeListValue(CodeLists.CITY, "CITY_ATHENS", "Athens", 10);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    private final CodeListValue languages = new CodeListValue(CodeLists.TECH_GROUP, "TG_LANGUAGE", "Languages", 10);
    private final CodeListValue databases = new CodeListValue(CodeLists.TECH_GROUP, "TG_DATABASE", "Databases", 30);
    private final CodeListValue java = technology("TECH_JAVA", 10);
    private final CodeListValue kotlin = technology("TECH_KOTLIN", 20);
    private final CodeListValue plsql = technology("TECH_PLSQL", 160);
    private final CodeListValue athens = new CodeListValue(CodeLists.CITY, "CITY_ATHENS", "Athens", 10);

    private final User maria = new User("maria", "maria@example.com", "x", "Maria", "P", Role.CANDIDATE);

    private CodeListValue technology(String ucode, int order) {
        CodeListValue value = new CodeListValue(CodeLists.TECHNOLOGY, ucode, ucode.substring(5), order);
        value.changeGroup(languages);
        return value;
    }

    private static List<CodeListValue> manyTechnologies(int count) {
        CodeListValue group = new CodeListValue(CodeLists.TECH_GROUP, "TG_TOOL", "Tools", 40);
        return IntStream.rangeClosed(1, count).mapToObj(n -> {
            CodeListValue value = new CodeListValue(CodeLists.TECHNOLOGY, "TECH_" + n, "Tech " + n, n);
            value.changeGroup(group);
            return value;
        }).toList();
    }

    // ηλικία

    @Test
    void aCandidateIsFrom18To100YearsOld() {
        assertThat(User.isOfAllowedAge(LocalDate.of(2008, 12, 11), TODAY)).isTrue();
        assertThat(User.isOfAllowedAge(LocalDate.of(2008, 12, 12), TODAY)).isFalse();
        assertThat(User.isOfAllowedAge(LocalDate.of(1926, 12, 12), TODAY)).isTrue();
        assertThat(User.isOfAllowedAge(LocalDate.of(1925, 12, 10), TODAY)).isFalse();
        assertThat(User.isOfAllowedAge(TODAY.plusDays(1), TODAY)).isFalse();
        assertThat(User.isOfAllowedAge(null, TODAY)).isFalse();
    }

    @Test
    void theCityOfACandidateComesFromTheCityList() {
        maria.changePersonalDetails(LocalDate.of(1990, 5, 1), athens);

        assertThat(maria.getCity()).isSameAs(athens);
        assertThat(maria.getBirthDate()).isEqualTo(LocalDate.of(1990, 5, 1));
        assertThatThrownBy(() -> maria.changePersonalDetails(LocalDate.of(1990, 5, 1), java))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ομάδες

    @Test
    void aTechnologyBelongsToAGroupOfTheGroupList() {
        assertThat(java.getGroup()).isSameAs(languages);
        java.changeGroup(databases);
        assertThat(java.getGroup()).isSameAs(databases);

        assertThatThrownBy(() -> java.changeGroup(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> java.changeGroup(athens)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> athens.changeGroup(languages)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theLevelsAreOrdered() {
        assertThat(TechnologySkill.atLeast(9, 6)).isTrue();
        assertThat(TechnologySkill.atLeast(6, 6)).isTrue();
        assertThat(TechnologySkill.atLeast(3, 6)).isFalse();
        assertThat(TechnologySkill.atLeast(3, null)).isTrue();
        assertThatThrownBy(() -> new TechnologySkill(null, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TechnologySkill(null, 11)).isInstanceOf(IllegalArgumentException.class);
    }

    // υποψήφιος

    @Test
    void aCandidateKeepsTheirTechnologiesInTheOrderOfTheList() {
        maria.changeTechnologies(List.of(new TechnologySkill(plsql, 9),
                new TechnologySkill(java, 6)));

        assertThat(maria.getTechnologies()).extracting(row -> row.getTechnology().getUcode() + ":" + row.getLevel())
                .containsExactly("TECH_JAVA:6", "TECH_PLSQL:9");
    }

    @Test
    void aChangeKeepsTheRowsThatStayAndUpdatesTheirLevel() {
        maria.changeTechnologies(List.of(new TechnologySkill(java, 3),
                new TechnologySkill(kotlin, 3)));
        UserTechnology kept = maria.getTechnologies().getFirst();

        maria.changeTechnologies(List.of(new TechnologySkill(java, 9),
                new TechnologySkill(plsql, 6)));

        assertThat(maria.getTechnologies()).extracting(row -> row.getTechnology().getUcode() + ":" + row.getLevel())
                .containsExactly("TECH_JAVA:9", "TECH_PLSQL:6");
        assertThat(maria.getTechnologies().getFirst()).isSameAs(kept);
    }

    @Test
    void aCandidateTechnologyNeedsALevelAndAValueOfTheTechnologyList() {
        assertThatThrownBy(() -> maria.changeTechnologies(List.of(new TechnologySkill(java, null))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> maria.changeTechnologies(List.of(new TechnologySkill(athens, 6))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(maria.getTechnologies()).isEmpty();
    }

    @Test
    void aCandidateHasAtMost20Technologies() {
        List<TechnologySkill> skills = manyTechnologies(21).stream()
                .map(value -> new TechnologySkill(value, 6)).toList();

        maria.changeTechnologies(skills.subList(0, 20));
        assertThat(maria.getTechnologies()).hasSize(20);
        assertThatThrownBy(() -> maria.changeTechnologies(skills)).isInstanceOf(IllegalArgumentException.class);
    }

    // εταιρεία

    @Test
    void aCompanyHasUpTo30Technologies() {
        Company acme = new Company("Acme", null, null);
        acme.changeTechnologies(List.of(plsql, java, java));
        assertThat(acme.getTechnologies()).containsExactly(java, plsql);

        assertThatThrownBy(() -> acme.changeTechnologies(manyTechnologies(31)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> acme.changeTechnologies(List.of(athens)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // αγγελία

    @Test
    void aPostingAsksForUpTo10TechnologiesWithAnOptionalLevel() throws Exception {
        Company acme = new Company("Acme", null, null);
        RecruiterProfile anna = new RecruiterProfile(
                new User("anna", "anna@acme.example", "x", "Anna", "R", Role.RECRUITER), acme, false);
        CodeListValue backend = new CodeListValue(CodeLists.JOB_CATEGORY, "CAT_BACKEND", "Backend", 10);
        JobPosting posting = JobPosting.create(anna, new JobPostingDetails("Java developer", "Spring Boot", backend,
                ATHENS, WorkMode.HYBRID, EmploymentType.FULL_TIME, ExperienceLevel.MID, null, null, 1, null));

        posting.changeTechnologies(List.of(new TechnologySkill(kotlin, null), new TechnologySkill(java, 6)));

        assertThat(posting.getTechnologies()).extracting(row -> row.getTechnology().getUcode() + ":" + row.getMinLevel())
                .containsExactly("TECH_JAVA:6", "TECH_KOTLIN:null");
        assertThatThrownBy(() -> posting.changeTechnologies(manyTechnologies(11).stream()
                .map(value -> new TechnologySkill(value, null)).toList()))
                .isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> posting.changeTechnologies(List.of(new TechnologySkill(athens, null))))
                .isInstanceOf(EntityInvalidArgumentException.class);
    }
}
