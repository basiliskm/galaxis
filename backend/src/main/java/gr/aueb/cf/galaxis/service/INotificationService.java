package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.NotificationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.dto.UnreadNotificationsDTO;
import gr.aueb.cf.galaxis.model.User;

import java.util.UUID;

public interface INotificationService {
    PageDTO<NotificationReadOnlyDTO> getNotifications(User user, boolean unreadOnly, int page, int size);

    UnreadNotificationsDTO countUnread(User user);

    NotificationReadOnlyDTO markRead(UUID uuid, User user) throws EntityNotFoundException;

    void markAllRead(User user);
}
