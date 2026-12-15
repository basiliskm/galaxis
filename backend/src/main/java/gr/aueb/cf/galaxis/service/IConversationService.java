package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ConversationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.MessageReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.UnreadConversationsDTO;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

public interface IConversationService {
    ConversationReadOnlyDTO start(UUID applicationUuid, User recruiter)
            throws EntityNotFoundException, EntityInvalidStateException;

    List<ConversationReadOnlyDTO> getConversations(User user);

    ConversationReadOnlyDTO getConversation(UUID uuid, User user) throws EntityNotFoundException;

    List<MessageReadOnlyDTO> getMessages(UUID uuid, Long before, int size, User user) throws EntityNotFoundException;

    MessageReadOnlyDTO send(UUID uuid, String body, MultipartFile file, User sender)
            throws EntityNotFoundException, EntityInvalidArgumentException;

    AttachmentDownload getFile(UUID uuid, long messageId, User user) throws EntityNotFoundException;

    void markRead(UUID uuid, User user) throws EntityNotFoundException;

    ConversationReadOnlyDTO mute(UUID uuid, boolean muted, User user) throws EntityNotFoundException;

    void clear(UUID uuid, User user) throws EntityNotFoundException;

    UnreadConversationsDTO countUnread(User user);

    record AttachmentDownload(String fileName, String contentType, long sizeBytes, Resource content) {
    }
}
