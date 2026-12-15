package gr.aueb.cf.galaxis.model;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversationTest {
    private static final Instant NINE = Instant.parse("2026-12-15T09:00:00Z");
    private static final Instant TEN = Instant.parse("2026-12-15T10:00:00Z");

    private final User anna = new User("anna", "anna@acme.example", "x", "Anna", "R", Role.RECRUITER);
    private final User maria = new User("maria", "maria@example.com", "x", "Maria", "P", Role.CANDIDATE);
    private final User eleni = new User("eleni", "eleni@example.com", "x", "Eleni", "M", Role.CANDIDATE);
    private final Conversation conversation = new Conversation(anna, maria, new Company("Acme", null, null));

    @Test
    void onlyItsTwoPeopleTakePart() throws Exception {
        assertThat(conversation.isParticipant(anna)).isTrue();
        assertThat(conversation.isParticipant(maria)).isTrue();
        assertThat(conversation.isParticipant(eleni)).isFalse();
        assertThat(conversation.otherThan(anna)).isEqualTo(maria);
        assertThat(conversation.otherThan(maria)).isEqualTo(anna);
        assertThat(conversation.getParticipants()).hasSize(2);

        assertThatThrownBy(() -> conversation.send(eleni, "Hi", null)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void aMessageHasTextOrAFileAndAtMost4000Characters() throws Exception {
        StoredFile file = new StoredFile("cv.pdf", "application/pdf", 10, "messages/2026/12/a.pdf");

        assertThat(conversation.send(anna, "  Hello  ", null).getBody()).isEqualTo("Hello");
        Message onlyFile = conversation.send(maria, "   ", file);
        assertThat(onlyFile.getBody()).isNull();
        assertThat(onlyFile.getFile()).isEqualTo(file);
        assertThat(conversation.send(anna, "x".repeat(4000), null).getBody()).hasSize(4000);

        assertThatThrownBy(() -> conversation.send(anna, " ", null)).isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> conversation.send(anna, null, null)).isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> conversation.send(anna, "x".repeat(4001), null))
                .isInstanceOf(EntityInvalidArgumentException.class);
    }

    @Test
    void deletedForMeHidesWhatCameBeforeAndForBothFromTheEarlierDeletion() throws Exception {
        ConversationParticipant forMaria = conversation.participant(maria);
        assertThat(forMaria.sees(NINE)).isTrue();
        assertThat(conversation.clearedForBoth()).isNull();

        forMaria.clear(TEN);
        assertThat(forMaria.sees(NINE)).isFalse();
        assertThat(forMaria.sees(TEN)).isFalse();
        assertThat(forMaria.sees(TEN.plusMillis(1))).isTrue();
        assertThat(forMaria.getLastReadAt()).isEqualTo(TEN);
        assertThat(conversation.clearedForBoth()).isNull();

        conversation.participant(anna).clear(NINE);
        assertThat(conversation.clearedForBoth()).isEqualTo(NINE);
    }

    @Test
    void readUpToNeverGoesBack() throws Exception {
        ConversationParticipant forAnna = conversation.participant(anna);
        forAnna.readUpTo(TEN);
        forAnna.readUpTo(NINE);
        assertThat(forAnna.getLastReadAt()).isEqualTo(TEN);

        forAnna.mute(true);
        assertThat(forAnna.isMuted()).isTrue();
        assertThat(conversation.participant(maria).isMuted()).isFalse();
    }
}
