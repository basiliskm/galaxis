package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ActionCommentDTO;
import gr.aueb.cf.galaxis.dto.ApplicationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.ApplicationSummaryDTO;
import gr.aueb.cf.galaxis.dto.ErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.InterviewInsertDTO;
import gr.aueb.cf.galaxis.dto.JobStatsDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.service.CvDownload;
import gr.aueb.cf.galaxis.service.IApplicationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static gr.aueb.cf.galaxis.dto.ActionCommentDTO.commentOf;

@RestController
@RequiredArgsConstructor
@Tag(name = "Applications", description = "Applying for a job and the hiring pipeline")
@SecurityRequirement(name = "Bearer Authentication")
@ApiResponse(responseCode = "401", description = "Not logged in",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
@ApiResponse(responseCode = "403", description = "Wrong role for this action",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
@ApiResponse(responseCode = "404", description = "No such application or job posting, or not visible to you",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
public class ApplicationRestController {
    private final IApplicationService applicationService;

    // ο υποψήφιος κάνει αίτηση

    @Operation(summary = "Apply for a job with a PDF CV and an optional cover letter",
            description = "Without the part cv the application takes the CV of your account (PUT /api/account/cv); "
                    + "either way it keeps its own copy.", responses = {
            @ApiResponse(responseCode = "201", description = "Application submitted"),
            @ApiResponse(responseCode = "400", description = "No CV here or in the account, not a PDF, "
                    + "or cover letter too long",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Already applied, or the job is not accepting applications",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "413", description = "The CV is larger than 5 MB",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping(path = "/api/jobs/{uuid}/applications", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApplicationReadOnlyDTO> apply(@PathVariable UUID uuid,
                                                        @RequestPart(value = "cv", required = false) MultipartFile cv,
                                                        @RequestParam(value = "coverLetter", required = false)
                                                        String coverLetter,
                                                        @AuthenticationPrincipal User candidate)
            throws EntityNotFoundException, EntityAlreadyExistsException, EntityNotAuthorizedException,
            EntityInvalidStateException, EntityInvalidArgumentException {
        return ResponseEntity.status(HttpStatus.CREATED).body(applicationService.apply(uuid, cv, coverLetter, candidate));
    }

    // λίστες

    @Operation(summary = "My applications (candidate), newest first")
    @GetMapping("/api/applications/mine")
    public ResponseEntity<PageDTO<ApplicationSummaryDTO>> getMyApplications(
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable,
            @AuthenticationPrincipal User candidate) {
        return ResponseEntity.ok(applicationService.getMyApplications(candidate, pageable));
    }

    @Operation(summary = "The applications of one of your company's job postings, optionally of one stage")
    @GetMapping("/api/jobs/{uuid}/applications")
    public ResponseEntity<PageDTO<ApplicationSummaryDTO>> getPostingApplications(
            @PathVariable UUID uuid,
            @RequestParam(required = false) ApplicationStatus status,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.ASC)
            Pageable pageable,
            @AuthenticationPrincipal User recruiter)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(applicationService.getPostingApplications(uuid, status, pageable, recruiter));
    }

    @Operation(summary = "Applications per stage, openings, hires and open offers of one of your company's postings")
    @GetMapping("/api/jobs/{uuid}/stats")
    public ResponseEntity<JobStatsDTO> getStats(@PathVariable UUID uuid, @AuthenticationPrincipal User recruiter)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(applicationService.getStats(uuid, recruiter));
    }

    // μία αίτηση

    @Operation(summary = "One application with its history, interviews and the actions available to you")
    @GetMapping("/api/applications/{uuid}")
    public ResponseEntity<ApplicationReadOnlyDTO> getApplication(@PathVariable UUID uuid,
                                                                 @AuthenticationPrincipal User viewer)
            throws EntityNotFoundException {
        return ResponseEntity.ok(applicationService.getApplication(uuid, viewer));
    }

    @Operation(summary = "Download the CV of an application")
    @GetMapping("/api/applications/{uuid}/cv")
    public ResponseEntity<Resource> getCv(@PathVariable UUID uuid, @AuthenticationPrincipal User viewer)
            throws EntityNotFoundException {
        CvDownload cv = applicationService.getCv(uuid, viewer);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(cv.sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(cv.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(cv.content());
    }

    // ενέργειες της εταιρείας

    @Operation(summary = "Move a submitted application to screening", responses = {
            @ApiResponse(responseCode = "200", description = "Application in screening"),
            @ApiResponse(responseCode = "409", description = "Not allowed from the current stage",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/applications/{uuid}/screen")
    public ResponseEntity<ApplicationReadOnlyDTO> screen(@PathVariable UUID uuid,
                                                         @Valid @RequestBody(required = false) ActionCommentDTO body,
                                                         @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(applicationService.screen(uuid, commentOf(body), actor));
    }

    @Operation(summary = "Schedule an interview round", responses = {
            @ApiResponse(responseCode = "201", description = "Interview scheduled; the application is in the interview stage"),
            @ApiResponse(responseCode = "400", description = "Missing or past date, or fields too long",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Not allowed from the current stage",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/applications/{uuid}/interviews")
    public ResponseEntity<ApplicationReadOnlyDTO> scheduleInterview(@PathVariable UUID uuid,
                                                                    @Valid @RequestBody InterviewInsertDTO dto,
                                                                    @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        return ResponseEntity.status(HttpStatus.CREATED).body(applicationService.scheduleInterview(uuid, dto, actor));
    }

    @Operation(summary = "Make an offer after the interviews", responses = {
            @ApiResponse(responseCode = "200", description = "Offer made"),
            @ApiResponse(responseCode = "409", description = "Not allowed from the current stage, no free opening, "
                    + "or another offer took the last opening at the same time",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/applications/{uuid}/offer")
    public ResponseEntity<ApplicationReadOnlyDTO> makeOffer(@PathVariable UUID uuid,
                                                            @Valid @RequestBody(required = false) ActionCommentDTO body,
                                                            @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(applicationService.makeOffer(uuid, commentOf(body), actor));
    }

    @Operation(summary = "Reject an application; the comment is required and the candidate sees it", responses = {
            @ApiResponse(responseCode = "200", description = "Application rejected"),
            @ApiResponse(responseCode = "400", description = "No comment",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "The application is already final",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/applications/{uuid}/reject")
    public ResponseEntity<ApplicationReadOnlyDTO> reject(@PathVariable UUID uuid,
                                                         @Valid @RequestBody(required = false) ActionCommentDTO body,
                                                         @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        return ResponseEntity.ok(applicationService.reject(uuid, commentOf(body), actor));
    }

    // ενέργειες του υποψηφίου

    @Operation(summary = "Accept the offer; if every opening is now filled, the posting closes for the rest",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Hired"),
                    @ApiResponse(responseCode = "409", description = "There is no open offer",
                            content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
            })
    @PostMapping("/api/applications/{uuid}/accept-offer")
    public ResponseEntity<ApplicationReadOnlyDTO> acceptOffer(@PathVariable UUID uuid,
                                                              @Valid @RequestBody(required = false) ActionCommentDTO body,
                                                              @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(applicationService.acceptOffer(uuid, commentOf(body), actor));
    }

    @Operation(summary = "Decline the offer; the opening becomes available again", responses = {
            @ApiResponse(responseCode = "200", description = "Offer declined"),
            @ApiResponse(responseCode = "409", description = "There is no open offer",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/applications/{uuid}/decline-offer")
    public ResponseEntity<ApplicationReadOnlyDTO> declineOffer(@PathVariable UUID uuid,
                                                               @Valid @RequestBody(required = false) ActionCommentDTO body,
                                                               @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(applicationService.declineOffer(uuid, commentOf(body), actor));
    }

    @Operation(summary = "Withdraw before an offer is made", responses = {
            @ApiResponse(responseCode = "200", description = "Application withdrawn"),
            @ApiResponse(responseCode = "409", description = "Already offered or final: decline the offer instead",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/api/applications/{uuid}/withdraw")
    public ResponseEntity<ApplicationReadOnlyDTO> withdraw(@PathVariable UUID uuid,
                                                           @Valid @RequestBody(required = false) ActionCommentDTO body,
                                                           @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(applicationService.withdraw(uuid, commentOf(body), actor));
    }
}
