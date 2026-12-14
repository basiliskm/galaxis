package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.core.filters.JobFilters;
import gr.aueb.cf.galaxis.dto.ErrorResponseDTO;
import gr.aueb.cf.galaxis.dto.JobPostingInsertDTO;
import gr.aueb.cf.galaxis.dto.JobPostingReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.service.IJobPostingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/jobs")
@RequiredArgsConstructor
@Tag(name = "Job postings", description = "The catalogue of job postings")
@SecurityRequirement(name = "Bearer Authentication")
@ApiResponse(responseCode = "401", description = "Not logged in",
        content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
public class JobPostingRestController {
    private final IJobPostingService jobPostingService;

    @Operation(summary = "Search the catalogue",
            description = "Candidates see open postings and the ones they applied to; recruiters also see all of "
                    + "their company's postings, including drafts; admins see everything. A repeated filter means any of its "
                    + "values. Sort by createdAt, title, salaryMax or applicationDeadline; postings without the value come last.")
    @GetMapping
    public ResponseEntity<PageDTO<JobPostingReadOnlyDTO>> getJobs(
            @ParameterObject JobFilters filters,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable,
            @AuthenticationPrincipal User viewer) {
        return ResponseEntity.ok(jobPostingService.getJobs(filters, pageable, viewer));
    }

    @Operation(summary = "One job posting", responses = {
            @ApiResponse(responseCode = "200", description = "The job posting"),
            @ApiResponse(responseCode = "404", description = "No such job posting, or not visible to you",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @GetMapping("/{uuid}")
    public ResponseEntity<JobPostingReadOnlyDTO> getJob(@PathVariable UUID uuid, @AuthenticationPrincipal User viewer)
            throws EntityNotFoundException {
        return ResponseEntity.ok(jobPostingService.getJob(uuid, viewer));
    }

    @Operation(summary = "Create a job posting (as a draft) for your company", responses = {
            @ApiResponse(responseCode = "201", description = "Draft created"),
            @ApiResponse(responseCode = "400", description = "Invalid fields or unknown category",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "403", description = "Not a recruiter",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Your account is not linked to a company",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping
    public ResponseEntity<JobPostingReadOnlyDTO> createJob(@Valid @RequestBody JobPostingInsertDTO dto,
                                                           @AuthenticationPrincipal User recruiter)
            throws EntityNotAuthorizedException, EntityInvalidArgumentException, EntityInvalidStateException {
        return ResponseEntity.status(HttpStatus.CREATED).body(jobPostingService.createJob(dto, recruiter));
    }

    @Operation(summary = "Change one of your company's job postings", responses = {
            @ApiResponse(responseCode = "200", description = "Job posting updated"),
            @ApiResponse(responseCode = "400", description = "Invalid fields, or fewer openings than hires and open offers",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "403", description = "The job posting belongs to another company",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "The job posting is filled or closed, or changed at the same time",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PutMapping("/{uuid}")
    public ResponseEntity<JobPostingReadOnlyDTO> updateJob(@PathVariable UUID uuid,
                                                           @Valid @RequestBody JobPostingInsertDTO dto,
                                                           @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        return ResponseEntity.ok(jobPostingService.updateJob(uuid, dto, actor));
    }

    @Operation(summary = "Delete a draft job posting", responses = {
            @ApiResponse(responseCode = "204", description = "Deleted"),
            @ApiResponse(responseCode = "403", description = "The job posting belongs to another company",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "Not a draft: close it instead",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @DeleteMapping("/{uuid}")
    public ResponseEntity<Void> deleteJob(@PathVariable UUID uuid, @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        jobPostingService.deleteJob(uuid, actor);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Publish a draft: candidates can see it and apply", responses = {
            @ApiResponse(responseCode = "200", description = "Job posting is open"),
            @ApiResponse(responseCode = "400", description = "The application deadline has passed",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "403", description = "The job posting belongs to another company",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "The job posting is not a draft",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/{uuid}/publish")
    public ResponseEntity<JobPostingReadOnlyDTO> publishJob(@PathVariable UUID uuid, @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException,
            EntityInvalidArgumentException {
        return ResponseEntity.ok(jobPostingService.publishJob(uuid, actor));
    }

    @Operation(summary = "Close an open job posting: no new applications, the existing ones carry on", responses = {
            @ApiResponse(responseCode = "200", description = "Job posting closed"),
            @ApiResponse(responseCode = "403", description = "Neither a recruiter of the company nor an admin",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class))),
            @ApiResponse(responseCode = "409", description = "The job posting is not open",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDTO.class)))
    })
    @PostMapping("/{uuid}/close")
    public ResponseEntity<JobPostingReadOnlyDTO> closeJob(@PathVariable UUID uuid, @AuthenticationPrincipal User actor)
            throws EntityNotFoundException, EntityNotAuthorizedException, EntityInvalidStateException {
        return ResponseEntity.ok(jobPostingService.closeJob(uuid, actor));
    }
}
