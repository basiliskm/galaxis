package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.NotificationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.dto.UnreadNotificationsDTO;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.service.INotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@Tag(name = "Notifications", description = "The notification centre: new applications, status changes, "
        + "answers of candidates and filled job postings")
@SecurityRequirement(name = "Bearer Authentication")
@ApiResponse(responseCode = "401", description = "Not logged in",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
@ApiResponse(responseCode = "403", description = "Only candidates and recruiters have notifications",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
public class NotificationRestController {
    private final INotificationService notificationService;

    @Operation(summary = "My notifications, the newest first",
            description = "unread=true for the unread ones only. At most 50 per page. New ones also arrive live "
                    + "as the event notification of /api/events.")
    @GetMapping("/api/notifications")
    public ResponseEntity<PageDTO<NotificationReadOnlyDTO>> getNotifications(
            @RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(notificationService.getNotifications(user, unread, page, size));
    }

    @Operation(summary = "How many notifications are unread: the number on the bell")
    @GetMapping("/api/notifications/unread")
    public ResponseEntity<UnreadNotificationsDTO> countUnread(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(notificationService.countUnread(user));
    }

    @Operation(summary = "Mark one notification as read", responses = {
            @ApiResponse(responseCode = "200", description = "The notification, now read"),
            @ApiResponse(responseCode = "404", description = "No such notification, or it is not yours",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/notifications/{uuid}/read")
    public ResponseEntity<NotificationReadOnlyDTO> markRead(@PathVariable UUID uuid, @AuthenticationPrincipal User user)
            throws EntityNotFoundException {
        return ResponseEntity.ok(notificationService.markRead(uuid, user));
    }

    @Operation(summary = "Mark all my notifications as read")
    @PostMapping("/api/notifications/read")
    public ResponseEntity<Void> markAllRead(@AuthenticationPrincipal User user) {
        notificationService.markAllRead(user);
        return ResponseEntity.noContent().build();
    }
}
