package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.AppGenericException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ChatEventDTO;
import gr.aueb.cf.galaxis.dto.ConversationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.MessageReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.UnreadConversationsDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.Conversation;
import gr.aueb.cf.galaxis.model.ConversationParticipant;
import gr.aueb.cf.galaxis.model.Message;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.StoredFile;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.ApplicationRepository;
import gr.aueb.cf.galaxis.repository.ConversationRepository;
import gr.aueb.cf.galaxis.repository.MessageRepository;
import gr.aueb.cf.galaxis.repository.MessageRepository.UnreadCount;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.service.ChatEvents.ChatEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ConversationService implements IConversationService {
    private static final String CODE = "Conversation";
    public static final int MAX_PAGE = 50;

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ApplicationRepository applicationRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final IFileStorageService fileStorageService;
    private final UploadedFiles uploadedFiles;
    private final ApplicationEventPublisher events;
    private final Mapper mapper;
    private final Clock clock;

    // Μόνο ο recruiter ξεκινά, και μόνο με υποψήφιο που έκανε αίτηση στην εταιρεία του. Αν υπάρχει ήδη, ανοίγει αυτή.
    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ConversationReadOnlyDTO start(UUID applicationUuid, User recruiter)
            throws EntityNotFoundException, EntityInvalidStateException {
        RecruiterProfile profile = recruiterProfileRepository.findByUser(recruiter)
                .orElseThrow(() -> new EntityInvalidStateException("RecruiterProfile",
                        "Your account is not linked to a company; ask an administrator"));
        Application application = applicationRepository.findByUuid(applicationUuid)
                .filter(a -> a.getCompany().equals(profile.getCompany()))
                .orElseThrow(() -> new EntityNotFoundException("Application", "Application " + applicationUuid + " not found"));
        User candidate = application.getCandidate();
        if (candidate.isDeleted()) {
            throw new EntityInvalidStateException(CODE, "The account of the candidate was deleted");
        }

        Conversation conversation = conversationRepository.findByRecruiterAndCandidate(recruiter, candidate)
                .orElseGet(() -> {
                    Conversation started = conversationRepository.save(
                            new Conversation(recruiter, candidate, profile.getCompany()));
                    log.info("Conversation uuid={} started by recruiter={} with candidate={}",
                            started.getUuid(), recruiter.getUuid(), candidate.getUuid());
                    return started;
                });
        return getConversationOf(conversation, recruiter);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConversationReadOnlyDTO> getConversations(User user) {
        List<ConversationParticipant> mine = conversationRepository.findVisibleTo(user);
        if (mine.isEmpty()) {
            return List.of();
        }
        List<Conversation> conversations = mine.stream().map(ConversationParticipant::getConversation).toList();
        Map<Long, Long> unread = messageRepository.countUnread(user).stream()
                .collect(Collectors.toMap(UnreadCount::getConversationId, UnreadCount::getUnread));
        Map<Long, Message> last = messageRepository.findLastOf(conversations).stream()
                .collect(Collectors.toMap(m -> m.getConversation().getId(), Function.identity()));

        List<ConversationReadOnlyDTO> result = new ArrayList<>();
        for (ConversationParticipant me : mine) {
            Conversation conversation = me.getConversation();
            result.add(toDTO(conversation, user, last.get(conversation.getId()),
                    unread.getOrDefault(conversation.getId(), 0L)));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public ConversationReadOnlyDTO getConversation(UUID uuid, User user) throws EntityNotFoundException {
        return getConversationOf(find(uuid, user), user);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MessageReadOnlyDTO> getMessages(UUID uuid, Long before, int size, User user)
            throws EntityNotFoundException {
        Conversation conversation = find(uuid, user);
        ConversationParticipant me = conversation.participant(user);
        List<Message> page = new ArrayList<>(messageRepository.findPage(conversation, me.getClearedAt(), before,
                PageRequest.of(0, Math.clamp(size, 1, MAX_PAGE))));
        // από τη βάση έρχονται από το πιο πρόσφατο· η οθόνη τα θέλει με τη σειρά που γράφτηκαν
        Collections.reverse(page);
        return page.stream().map(m -> mapper.mapToMessageReadOnlyDTO(m, user)).toList();
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public MessageReadOnlyDTO send(UUID uuid, String body, MultipartFile file, User sender)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        Conversation conversation = find(uuid, sender);
        StoredFile stored = null;
        if (file != null && !file.isEmpty()) {
            stored = fileStorageService.storeAttachment(file);
            uploadedFiles.removeUnlessCommitted(stored.storagePath());
        }
        Message message = messageRepository.save(conversation.send(sender, body, stored));
        conversation.delivered(message);

        User recipient = conversation.otherThan(sender);
        boolean muted = conversation.participant(recipient).isMuted();
        String id = conversation.getUuid().toString();
        publish(recipient, "message", ChatEventDTO.message(id, mapper.mapToMessageReadOnlyDTO(message, recipient),
                mapper.mapToChatPersonDTO(sender), muted));
        publish(sender, "message", ChatEventDTO.message(id, mapper.mapToMessageReadOnlyDTO(message, sender),
                mapper.mapToChatPersonDTO(sender), false));
        log.info("Message id={} sent in conversation={} by user={} file={}", message.getId(), uuid, sender.getUuid(),
                stored != null);
        return mapper.mapToMessageReadOnlyDTO(message, sender);
    }

    @Override
    @Transactional(readOnly = true)
    public AttachmentDownload getFile(UUID uuid, long messageId, User user) throws EntityNotFoundException {
        Conversation conversation = find(uuid, user);
        ConversationParticipant me = conversation.participant(user);
        Message message = messageRepository.findById(messageId)
                .filter(m -> m.getConversation().equals(conversation) && m.getFile() != null)
                .filter(m -> me.sees(m.getSentAt()))
                .orElseThrow(() -> new EntityNotFoundException("MessageFile", "No such file"));
        StoredFile file = message.getFile();
        return new AttachmentDownload(file.fileName(), file.contentType(), file.sizeBytes(),
                fileStorageService.loadAttachment(file.storagePath()));
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public void markRead(UUID uuid, User user) throws EntityNotFoundException {
        Conversation conversation = find(uuid, user);
        Instant now = now();
        conversation.participant(user).readUpTo(now);
        String id = conversation.getUuid().toString();
        publish(conversation.otherThan(user), "read", ChatEventDTO.read(id, user.getUuid().toString(), now));
        publish(user, "changed", ChatEventDTO.changed(id));
    }

    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public ConversationReadOnlyDTO mute(UUID uuid, boolean muted, User user) throws EntityNotFoundException {
        Conversation conversation = find(uuid, user);
        conversation.participant(user).mute(muted);
        publish(user, "changed", ChatEventDTO.changed(conversation.getUuid().toString()));
        log.info("Conversation uuid={} muted={} by user={}", uuid, muted, user.getUuid());
        return getConversationOf(conversation, user);
    }

    // Διαγραφή για μένα· όταν τη διαγράψουν και οι δύο, ό,τι δεν βλέπει κανείς σβήνεται οριστικά, με τα αρχεία του.
    @Override
    @Transactional(rollbackFor = AppGenericException.class)
    public void clear(UUID uuid, User user) throws EntityNotFoundException {
        Conversation conversation = find(uuid, user);
        conversation.participant(user).clear(now());
        publish(user, "changed", ChatEventDTO.changed(conversation.getUuid().toString()));
        log.info("Conversation uuid={} deleted for user={}", uuid, user.getUuid());

        Instant upTo = conversation.clearedForBoth();
        if (upTo == null) {
            return;
        }
        conversationRepository.flush();
        List<String> files = messageRepository.findFilesUpTo(conversation, upTo);
        int deleted = messageRepository.deleteUpTo(conversation, upTo);
        files.forEach(uploadedFiles::remove);
        if (!messageRepository.existsByConversation(conversation)) {
            conversationRepository.delete(conversation);
            log.info("Conversation uuid={} deleted by both; {} messages removed", uuid, deleted);
        } else {
            log.info("Conversation uuid={}: {} messages seen by no one removed", uuid, deleted);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UnreadConversationsDTO countUnread(User user) {
        return new UnreadConversationsDTO(messageRepository.countUnreadConversations(user));
    }

    // βοηθητικά

    private Conversation find(UUID uuid, User user) throws EntityNotFoundException {
        return conversationRepository.findByUuid(uuid)
                .filter(c -> c.isParticipant(user))
                .orElseThrow(() -> new EntityNotFoundException(CODE, "Conversation " + uuid + " not found"));
    }

    private ConversationReadOnlyDTO getConversationOf(Conversation conversation, User user) throws EntityNotFoundException {
        ConversationParticipant me = conversation.participant(user);
        Message last = messageRepository.findLastOf(List.of(conversation)).stream().findFirst()
                .filter(m -> me.sees(m.getSentAt()))
                .orElse(null);
        return toDTO(conversation, user, last);
    }

    private ConversationReadOnlyDTO toDTO(Conversation conversation, User viewer, Message last) {
        long unread = messageRepository.countUnread(viewer).stream()
                .filter(c -> c.getConversationId().equals(conversation.getId()))
                .mapToLong(UnreadCount::getUnread)
                .sum();
        return toDTO(conversation, viewer, last, unread);
    }

    private ConversationReadOnlyDTO toDTO(Conversation conversation, User viewer, Message last, long unread) {
        try {
            User other = conversation.otherThan(viewer);
            return new ConversationReadOnlyDTO(
                    conversation.getUuid().toString(),
                    mapper.mapToChatPersonDTO(other),
                    mapper.mapToChatCompanyDTO(conversation.getCompany()),
                    conversation.getRecruiter().equals(viewer),
                    conversation.participant(viewer).isMuted(),
                    unread,
                    last == null ? null : mapper.mapToMessageReadOnlyDTO(last, viewer),
                    conversation.getLastMessageAt(),
                    conversation.participant(other).getLastReadAt());
        } catch (EntityNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private void publish(User user, String name, ChatEventDTO payload) {
        events.publishEvent(new ChatEvent(user.getId(), name, payload));
    }

    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
