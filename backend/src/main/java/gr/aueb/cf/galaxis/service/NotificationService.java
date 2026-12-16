package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.NotificationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.dto.UnreadNotificationsDTO;
import gr.aueb.cf.galaxis.mapper.Mapper;
import gr.aueb.cf.galaxis.model.Notification;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

// Το κέντρο ειδοποιήσεων του χρήστη: τις διαβάζει και τις σημειώνει διαβασμένες. Τις γράφει ο Notifier.
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService implements INotificationService {
    public static final int MAX_PAGE_SIZE = 50;

    private final NotificationRepository notificationRepository;
    private final ApplicationEventPublisher events;
    private final Mapper mapper;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public PageDTO<NotificationReadOnlyDTO> getNotifications(User user, boolean unreadOnly, int page, int size) {
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE));
        Page<Notification> notifications = unreadOnly
                ? notificationRepository.findUnreadOf(user, request)
                : notificationRepository.findAllOf(user, request);
        return PageDTO.of(notifications.map(mapper::mapToNotificationReadOnlyDTO));
    }

    @Override
    @Transactional(readOnly = true)
    public UnreadNotificationsDTO countUnread(User user) {
        return new UnreadNotificationsDTO(notificationRepository.countByUserAndReadAtIsNull(user));
    }

    @Override
    @Transactional
    public NotificationReadOnlyDTO markRead(UUID uuid, User user) throws EntityNotFoundException {
        Notification notification = notificationRepository.findByUuidAndUser(uuid, user)
                .orElseThrow(() -> new EntityNotFoundException("Notification", "Notification " + uuid + " not found"));
        if (!notification.isRead()) {
            notification.markRead(clock.instant());
            changed(user);
        }
        return mapper.mapToNotificationReadOnlyDTO(notification);
    }

    @Override
    @Transactional
    public void markAllRead(User user) {
        int read = notificationRepository.markAllRead(user, clock.instant());
        if (read > 0) {
            log.info("User uuid={} read {} notifications", user.getUuid(), read);
            changed(user);
        }
    }

    // Οι άλλες καρτέλες του ίδιου χρήστη ξαναμετρούν το καμπανάκι.
    private void changed(User user) {
        events.publishEvent(new ChatEvents.NotificationEvent(user.getId(), ChatEvents.NOTIFICATIONS_READ, Map.of()));
    }
}
