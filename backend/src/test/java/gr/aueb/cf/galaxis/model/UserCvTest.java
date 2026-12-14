package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserCvTest {
    private static final StoredFile CV = new StoredFile("maria.pdf", "application/pdf", 1_000, "2026/12/a.pdf");

    private static User user(Role role) {
        return new User("someone", "someone@example.com", "x", "Some", "One", role);
    }

    @Test
    void aCandidateKeepsOneCvAndCanRemoveIt() throws Exception {
        User candidate = user(Role.CANDIDATE);
        assertThat(candidate.getCv()).isNull();

        candidate.changeCv(CV);
        assertThat(candidate.getCv()).isEqualTo(CV);

        candidate.changeCv(null);
        assertThat(candidate.getCv()).isNull();
    }

    @Test
    void onlyACandidateKeepsACv() {
        assertThatThrownBy(() -> user(Role.RECRUITER).changeCv(CV))
                .isInstanceOf(EntityInvalidStateException.class)
                .hasMessageContaining("Only a candidate");
        assertThatThrownBy(() -> user(Role.ADMIN).changeCv(CV))
                .isInstanceOf(EntityInvalidStateException.class);
    }
}
