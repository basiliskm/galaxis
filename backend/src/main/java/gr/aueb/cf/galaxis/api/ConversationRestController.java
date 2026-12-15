package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ConversationMuteDTO;
import gr.aueb.cf.galaxis.dto.ConversationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.ConversationStartDTO;
import gr.aueb.cf.galaxis.dto.ErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.MessageReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.UnreadConversationsDTO;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.service.ChatEvents;
import gr.aueb.cf.galaxis.service.IConversationService;
import gr.aueb.cf.galaxis.service.IConversationService.AttachmentDownload;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@Tag(name = "Conversations", description = "Private messages between a recruiter and a candidate who applied")
@SecurityRequirement(name = "Bearer Authentication")
@ApiResponse(responseCode = "401", description = "Not logged in",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
@ApiResponse(responseCode = "403", description = "Wrong role for this action",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
@ApiResponse(responseCode = "404", description = "No such conversation, or you are not one of its two people",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
public class ConversationRestController {
    // Αυτά ανοίγουν μέσα στην εφαρμογή· τα Word / Excel κατεβαίνουν.
    private static final Set<String> INLINE = Set.of("application/pdf", "image/png", "image/jpeg", "image/webp");

    private final IConversationService conversationService;
    private final ChatEvents chatEvents;

    @Operation(summary = "Start a conversation with the candidate of an application to your company (recruiter)",
            description = "If you already have a conversation with this candidate, you get that one.", responses = {
            @ApiResponse(responseCode = "200", description = "The conversation"),
            @ApiResponse(responseCode = "409", description = "The account of the candidate was deleted, "
                    + "or your account has no company",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/conversations")
    public ResponseEntity<ConversationReadOnlyDTO> start(@Valid @RequestBody ConversationStartDTO dto,
                                                         @AuthenticationPrincipal User recruiter)
            throws EntityNotFoundException, EntityInvalidStateException {
        return ResponseEntity.ok(conversationService.start(dto.applicationUuid(), recruiter));
    }

    @Operation(summary = "My conversations, the most recent first",
            description = "Only those with a message after you deleted them; unread counts messages of the other person.")
    @GetMapping("/api/conversations")
    public ResponseEntity<List<ConversationReadOnlyDTO>> getConversations(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(conversationService.getConversations(user));
    }

    @Operation(summary = "How many conversations have unread messages, without the muted ones")
    @GetMapping("/api/conversations/unread")
    public ResponseEntity<UnreadConversationsDTO> countUnread(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(conversationService.countUnread(user));
    }

    @Operation(summary = "One conversation")
    @GetMapping("/api/conversations/{uuid}")
    public ResponseEntity<ConversationReadOnlyDTO> getConversation(@PathVariable UUID uuid,
                                                                   @AuthenticationPrincipal User user)
            throws EntityNotFoundException {
        return ResponseEntity.ok(conversationService.getConversation(uuid, user));
    }

    @Operation(summary = "Messages of a conversation in the order they were written",
            description = "The newest page by default; before = the id of the oldest message you have, for older ones.")
    @GetMapping("/api/conversations/{uuid}/messages")
    public ResponseEntity<List<MessageReadOnlyDTO>> getMessages(@PathVariable UUID uuid,
                                                                @RequestParam(required = false) Long before,
                                                                @RequestParam(defaultValue = "30") int size,
                                                                @AuthenticationPrincipal User user)
            throws EntityNotFoundException {
        return ResponseEntity.ok(conversationService.getMessages(uuid, before, size, user));
    }

    @Operation(summary = "Send a message with text, one file, or both",
            description = "File: PDF, PNG, JPEG, WebP, Word or Excel, at most 5 MB.", responses = {
            @ApiResponse(responseCode = "201", description = "Message sent"),
            @ApiResponse(responseCode = "400", description = "No text and no file, text over 4000 characters, "
                    + "or a file of another type",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "413", description = "The file is larger than 5 MB",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping(path = "/api/conversations/{uuid}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MessageReadOnlyDTO> send(@PathVariable UUID uuid,
                                                   @RequestParam(value = "body", required = false) String body,
                                                   @RequestPart(value = "file", required = false) MultipartFile file,
                                                   @AuthenticationPrincipal User sender)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        return ResponseEntity.status(HttpStatus.CREATED).body(conversationService.send(uuid, body, file, sender));
    }

    @Operation(summary = "The file of a message: PDF and images open in the browser, Word and Excel download")
    @GetMapping("/api/conversations/{uuid}/messages/{messageId}/file")
    public ResponseEntity<Resource> getFile(@PathVariable UUID uuid, @PathVariable long messageId,
                                            @AuthenticationPrincipal User user) throws EntityNotFoundException {
        AttachmentDownload file = conversationService.getFile(uuid, messageId, user);
        ContentDisposition.Builder disposition = INLINE.contains(file.contentType())
                ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.sizeBytes())
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        disposition.filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(file.content());
    }

    @Operation(summary = "I have read the conversation up to now; the other person sees it")
    @PostMapping("/api/conversations/{uuid}/read")
    public ResponseEntity<Void> markRead(@PathVariable UUID uuid, @AuthenticationPrincipal User user)
            throws EntityNotFoundException {
        conversationService.markRead(uuid, user);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Mute or unmute a conversation, only for you")
    @PutMapping("/api/conversations/{uuid}/mute")
    public ResponseEntity<ConversationReadOnlyDTO> mute(@PathVariable UUID uuid,
                                                        @Valid @RequestBody ConversationMuteDTO dto,
                                                        @AuthenticationPrincipal User user)
            throws EntityNotFoundException {
        return ResponseEntity.ok(conversationService.mute(uuid, dto.muted(), user));
    }

    @Operation(summary = "Delete a conversation for you",
            description = "The other person still sees it. A new message brings it back with the new messages only. "
                    + "When both have deleted it, the old messages and their files are removed for good.")
    @DeleteMapping("/api/conversations/{uuid}")
    public ResponseEntity<Void> clear(@PathVariable UUID uuid, @AuthenticationPrincipal User user)
            throws EntityNotFoundException {
        conversationService.clear(uuid, user);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Live events for the logged-in user (Server-Sent Events)",
            description = "Events: message (a new message), read (the other person read up to readAt), "
                    + "changed (a conversation of yours changed in another tab). Send the token in the Authorization header.")
    @GetMapping(path = "/api/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@AuthenticationPrincipal User user) {
        return chatEvents.subscribe(user.getId());
    }
}
