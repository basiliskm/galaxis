package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.authentication.HtmlMailSender;
import gr.aueb.cf.galaxis.core.ClockConfig;
import gr.aueb.cf.galaxis.model.Conversation;
import gr.aueb.cf.galaxis.model.ConversationParticipant;
import gr.aueb.cf.galaxis.model.Message;
import gr.aueb.cf.galaxis.model.Notification;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.MessageRepository;
import gr.aueb.cf.galaxis.repository.NotificationRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;

// Email για νέες αιτήσεις, αλλαγές κατάστασης και νέα μηνύματα (V34, docs/02 §30). Αποφάσεις χρήστη:
//   * φεύγει 5 λεπτά μετά, μόνο αν είναι ακόμη αδιάβαστο ΚΑΙ ο χρήστης δεν έχει ανοιχτή την εφαρμογή εκείνη τη
//     στιγμή· αλλιώς δεν φεύγει τίποτα (κάθε γεγονός κρίνεται μία φορά: mail_checked_at)·
//   * μαζεμένα: όσες ειδοποιήσεις δεν έχουν κριθεί πάνε σε ένα email, και ένα email ανά συνομιλία, ξανά μόνο
//     αφού τη διαβάσει (mailed_at)·
//   * μόνο σε όσους έχουν ανοιχτό τον διακόπτη του λογαριασμού, στη γλώσσα τους.
// Κάθε παραλήπτης κρίνεται στη δική του συναλλαγή, και το email φεύγει μετά το commit της: ένα λάθος σε έναν
// δεν σταματά τους άλλους, και ένα email δεν φεύγει δύο φορές.
@Slf4j
@Component
public class EmailNotifier {
    private final NotificationRepository notificationRepository;
    private final MessageRepository messageRepository;
    private final ChatEvents chatEvents;
    private final HtmlMailSender mailSender;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration delay;
    private final String frontendUrl;

    @PersistenceContext
    private EntityManager entityManager;

    public EmailNotifier(NotificationRepository notificationRepository, MessageRepository messageRepository,
                         ChatEvents chatEvents, HtmlMailSender mailSender, PlatformTransactionManager transactionManager,
                         Clock clock, @Value("${app.mail.notify-delay:PT5M}") Duration delay,
                         @Value("${app.frontend-url}") String frontendUrl) {
        this.notificationRepository = notificationRepository;
        this.messageRepository = messageRepository;
        this.chatEvents = chatEvents;
        this.mailSender = mailSender;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.delay = delay;
        this.frontendUrl = frontendUrl;
    }

    private record Outgoing(String to, Long userId, ActivityMail mail) {
    }

    @Scheduled(fixedDelayString = "${app.mail.notify-every:PT1M}", initialDelayString = "${app.mail.notify-every:PT1M}")
    public void run() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(delay);
        for (Long userId : notificationRepository.findRecipientsToMail(cutoff)) {
            judge("notifications", userId, () -> notifications(userId, now));
        }
        for (Long participantId : messageRepository.findParticipantsToMail(cutoff)) {
            judge("messages", participantId, () -> messages(participantId, now));
        }
    }

    private void judge(String what, Long id, Supplier<Outgoing> work) {
        Outgoing outgoing;
        try {
            outgoing = tx.execute(status -> work.get());
        } catch (RuntimeException e) {
            log.error("Email {} could not be judged id={}: {}", what, id, e.getMessage());
            return;
        }
        if (outgoing == null) {
            return;
        }
        try {
            mailSender.send(outgoing.to(), outgoing.mail().subject(), outgoing.mail().text(), outgoing.mail().html());
            log.info("Email {} sent userId={}", what, outgoing.userId());
        } catch (MailException e) {
            log.error("Email {} failed userId={}: {}", what, outgoing.userId(), e.getMessage());
        }
    }

    private Outgoing notifications(Long userId, Instant now) {
        List<Notification> pending = notificationRepository.findNotMailCheckedOf(userId);
        pending.forEach(notification -> notification.mailChecked(now));
        List<Notification> unread = pending.stream().filter(notification -> !notification.isRead()).toList();
        if (unread.isEmpty()) {
            return null;
        }
        User user = unread.getFirst().getUser();
        return mayMail(user)
                ? new Outgoing(user.getEmail(), user.getId(), ActivityMail.notifications(user, unread, frontendUrl, year(now)))
                : null;
    }

    private Outgoing messages(Long participantId, Instant now) {
        ConversationParticipant participant = entityManager.find(ConversationParticipant.class, participantId);
        User user = participant.getUser();
        Conversation conversation = participant.getConversation();
        Instant after = Stream.of(participant.getLastReadAt(), participant.getClearedAt())
                .filter(Objects::nonNull).max(Instant::compareTo).orElse(Instant.EPOCH);
        List<Message> unread = messageRepository.findFromOtherAfter(conversation, user, after);
        boolean send = !unread.isEmpty() && participant.mayBeMailed() && mayMail(user);
        participant.mailChecked(now, send);
        if (!send) {
            return null;
        }
        ActivityMail mail = ActivityMail.messages(user, conversation.otherThan(user), conversation.getCompany().getName(),
                unread, conversation.getUuid().toString(), frontendUrl, year(now));
        return new Outgoing(user.getEmail(), user.getId(), mail);
    }

    // Ανοιχτή καρτέλα = «μέσα στην εφαρμογή». Ο διακόπτης, ο ενεργός λογαριασμός και ένα email για να φύγει.
    private boolean mayMail(User user) {
        return user.isActive() && !user.isDeleted() && user.getEmail() != null && user.wantsEmailNotifications()
                && !chatEvents.isOnline(user.getId());
    }

    private static int year(Instant now) {
        return now.atZone(ClockConfig.ZONE).getYear();
    }
}
