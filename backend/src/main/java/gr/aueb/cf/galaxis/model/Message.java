package gr.aueb.cf.galaxis.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "messages")
public class Message extends AbstractEntity {
    public static final long MAX_FILE_BYTES = 5L * 1024 * 1024;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false, updatable = false)
    private Conversation conversation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false, updatable = false)
    private User sender;

    @Column(length = Conversation.MAX_BODY_LENGTH, updatable = false)
    private String body;

    @Column(name = "file_name", length = 255, updatable = false)
    private String fileName;

    @Column(name = "file_content_type", length = 100, updatable = false)
    private String fileContentType;

    @Column(name = "file_size_bytes", updatable = false)
    private Long fileSizeBytes;

    @Column(name = "file_storage_path", length = 500, updatable = false)
    private String fileStoragePath;

    Message(Conversation conversation, User sender, String body, StoredFile file) {
        this.conversation = conversation;
        this.sender = sender;
        this.body = body;
        if (file != null) {
            this.fileName = file.fileName();
            this.fileContentType = file.contentType();
            this.fileSizeBytes = file.sizeBytes();
            this.fileStoragePath = file.storagePath();
        }
    }

    public StoredFile getFile() {
        return fileName == null ? null : new StoredFile(fileName, fileContentType, fileSizeBytes, fileStoragePath);
    }

    // Η ώρα αποστολής είναι το created, που γράφεται όταν αποθηκευτεί το μήνυμα.
    public Instant getSentAt() {
        return getCreatedAt();
    }

    public boolean isFrom(User user) {
        return sender.equals(user);
    }
}
