package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.authentication.AuthenticationService;
import gr.aueb.cf.galaxis.authentication.ClientInfo;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.core.exceptions.VerificationException;
import gr.aueb.cf.galaxis.dto.AccountPreferencesDTO;
import gr.aueb.cf.galaxis.dto.AccountUpdateDTO;
import gr.aueb.cf.galaxis.dto.AuthenticationResponseDTO;
import gr.aueb.cf.galaxis.dto.EmailChangeDTO;
import gr.aueb.cf.galaxis.dto.EmailChangeStartDTO;
import gr.aueb.cf.galaxis.dto.ErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.PasswordChangeDTO;
import gr.aueb.cf.galaxis.dto.VerificationStartedDTO;
import gr.aueb.cf.galaxis.dto.UserReadOnlyDTO;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.service.CvDownload;
import gr.aueb.cf.galaxis.service.IAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/account")
@RequiredArgsConstructor
@Tag(name = "Account", description = "The logged-in user's own account")
@SecurityRequirement(name = "Bearer Authentication")
public class AccountRestController {
    private final IAccountService accountService;
    private final AuthenticationService authenticationService;

    @Operation(summary = "Change one's name, and for a candidate the employment status and 1 to 3 specialties",
            responses = {
            @ApiResponse(responseCode = "200", description = "The account"),
            @ApiResponse(responseCode = "400", description = "Invalid fields, or a value that is not active",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PutMapping
    public ResponseEntity<UserReadOnlyDTO> update(@Valid @RequestBody AccountUpdateDTO dto,
                                                  @AuthenticationPrincipal User viewer)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        return ResponseEntity.ok(accountService.update(viewer, dto));
    }

    @Operation(summary = "Change the preferences of the account: the language of the emails and the email notifications",
            description = "Both are optional; what is left out stays as it is. The app sends the language by itself "
                    + "when the user changes it or logs in. emailNotifications: emails for new applications, status "
                    + "changes and new messages, sent 5 minutes later and only when still unread and the user is not "
                    + "in the app.",
            responses = {
            @ApiResponse(responseCode = "200", description = "The account"),
            @ApiResponse(responseCode = "400", description = "A language other than el or en",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PutMapping("/preferences")
    public ResponseEntity<UserReadOnlyDTO> changePreferences(@Valid @RequestBody AccountPreferencesDTO dto,
                                                             @AuthenticationPrincipal User viewer)
            throws EntityNotFoundException {
        return ResponseEntity.ok(accountService.changePreferences(viewer, dto));
    }

    @Operation(summary = "Change the password",
            description = "Needs the current password, except for the first password of an account made with Google "
                    + "or GitHub (hasPassword false). Every other session is logged out; the answer carries a new "
                    + "token for this one.",
            responses = {
            @ApiResponse(responseCode = "200", description = "A new token"),
            @ApiResponse(responseCode = "400", description = "Wrong current password (CurrentPasswordInvalidArgument), "
                    + "or a weak or unconfirmed new one",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PutMapping("/password")
    public ResponseEntity<AuthenticationResponseDTO> changePassword(@Valid @RequestBody PasswordChangeDTO dto,
                                                                    @AuthenticationPrincipal User viewer,
                                                                    HttpServletRequest request)
            throws EntityInvalidArgumentException {
        return ResponseEntity.ok(authenticationService.changePassword(viewer, dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Step 1 of an email change: a code goes to the new email",
            description = "Then POST /api/auth/verifications/{verificationId} with the code, and PUT /api/account/email "
                    + "with the token it returns.",
            responses = {
            @ApiResponse(responseCode = "202", description = "The code was sent"),
            @ApiResponse(responseCode = "409", description = "The email belongs to another account (EmailAlreadyExists)",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "429", description = "Too many codes",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/email/code")
    public ResponseEntity<VerificationStartedDTO> startEmailChange(@Valid @RequestBody EmailChangeStartDTO dto,
                                                                   @AuthenticationPrincipal User viewer,
                                                                   HttpServletRequest request)
            throws EntityAlreadyExistsException, VerificationException {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(authenticationService.startEmailChange(viewer, dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Step 2 of an email change: the new email takes effect")
    @PutMapping("/email")
    public ResponseEntity<UserReadOnlyDTO> changeEmail(@Valid @RequestBody EmailChangeDTO dto,
                                                       @AuthenticationPrincipal User viewer, HttpServletRequest request)
            throws EntityAlreadyExistsException, VerificationException {
        return ResponseEntity.ok(authenticationService.changeEmail(viewer, dto, ClientInfo.of(request)));
    }

    @Operation(summary = "Upload a profile picture",
            description = "PNG, JPEG or WebP, at most 2 MB; the type is checked from the file's first bytes. "
                    + "The answer's avatar is the file name under GET /api/images/{name}.",
            responses = {
            @ApiResponse(responseCode = "200", description = "The account with the new picture"),
            @ApiResponse(responseCode = "400", description = "Not an image, or too large",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PutMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UserReadOnlyDTO> changeAvatar(@RequestPart("file") MultipartFile file,
                                                        @AuthenticationPrincipal User viewer)
            throws EntityNotFoundException, EntityInvalidArgumentException {
        return ResponseEntity.ok(accountService.changeAvatar(viewer, file));
    }

    @Operation(summary = "Remove the profile picture")
    @DeleteMapping("/avatar")
    public ResponseEntity<UserReadOnlyDTO> removeAvatar(@AuthenticationPrincipal User viewer)
            throws EntityNotFoundException {
        return ResponseEntity.ok(accountService.removeAvatar(viewer));
    }

    // το βιογραφικό του υποψηφίου

    @Operation(summary = "Upload or replace the CV of your account (candidate)",
            description = "A PDF of at most 5 MB. The application form offers it, and each application keeps its own "
                    + "copy, so changing it later does not change what a company has already received.",
            responses = {
            @ApiResponse(responseCode = "200", description = "The account with the new CV"),
            @ApiResponse(responseCode = "400", description = "Not a PDF, or larger than 5 MB",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PutMapping(value = "/cv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UserReadOnlyDTO> changeCv(@RequestPart("file") MultipartFile file,
                                                    @AuthenticationPrincipal User viewer)
            throws EntityNotFoundException, EntityInvalidArgumentException, EntityInvalidStateException {
        return ResponseEntity.ok(accountService.changeCv(viewer, file));
    }

    @Operation(summary = "Remove the CV of your account (candidate); past applications keep theirs")
    @DeleteMapping("/cv")
    public ResponseEntity<UserReadOnlyDTO> removeCv(@AuthenticationPrincipal User viewer)
            throws EntityNotFoundException, EntityInvalidStateException {
        return ResponseEntity.ok(accountService.removeCv(viewer));
    }

    @Operation(summary = "Download the CV of your account (candidate)", responses = {
            @ApiResponse(responseCode = "404", description = "There is no CV in your account",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @GetMapping("/cv")
    public ResponseEntity<Resource> getCv(@AuthenticationPrincipal User viewer) throws EntityNotFoundException {
        CvDownload cv = accountService.getCv(viewer);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(cv.sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(cv.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(cv.content());
    }
}
