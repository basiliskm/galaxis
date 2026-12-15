package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.authentication.CustomUserDetailsService;
import gr.aueb.cf.galaxis.authentication.JwtService;
import gr.aueb.cf.galaxis.core.exceptions.EntityAlreadyExistsException;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.dto.ApplicationReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.dto.StatusChangeDTO;
import gr.aueb.cf.galaxis.dto.UserSummaryDTO;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.service.CvDownload;
import gr.aueb.cf.galaxis.service.IApplicationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ApplicationRestController.class)
@AutoConfigureMockMvc(addFilters = false)
class ApplicationRestControllerTest {
    @Autowired private MockMvc mockMvc;

    @MockitoBean private IApplicationService applicationService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private static final UUID JOB = UUID.fromString("0b3c3a8e-0000-4000-8000-000000000001");
    private static final UUID APP = UUID.fromString("7d1e2f3a-0000-4000-8000-000000000002");
    private static final byte[] PDF = "%PDF-1.7 test".getBytes();

    private static final ApplicationReadOnlyDTO SUBMITTED = new ApplicationReadOnlyDTO(
            APP.toString(), JOB.toString(), "Java developer", "OPEN", 1L, "Acme",
            new UserSummaryDTO("8f6c1c1e-0000-4000-8000-000000000003", "Maria P"), "maria@example.com",
            "maria-p", null, List.of(), List.of(),
            "SUBMITTED", "Hello", "cv.pdf", (long) PDF.length,
            List.of(new StatusChangeDTO(null, "SUBMITTED", null, Instant.parse("2026-12-08T10:00:00Z"), null)),
            List.of(), List.of("WITHDRAW"), Instant.parse("2026-12-08T10:00:00Z"));

    // αίτηση (multipart)

    @Test
    void anApplicationIsAMultipartWithACvAndACoverLetter() throws Exception {
        when(applicationService.apply(eq(JOB), any(MultipartFile.class), eq("Hello"), any())).thenReturn(SUBMITTED);

        mockMvc.perform(multipart("/api/jobs/{uuid}/applications", JOB)
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf", PDF))
                        .param("coverLetter", "Hello"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.availableActions[0]").value("WITHDRAW"))
                .andExpect(jsonPath("$.history[0].toStatus").value("SUBMITTED"))
                // Η διαδρομή στον δίσκο δεν βγαίνει ποτέ προς τα έξω.
                .andExpect(jsonPath("$.cvStoragePath").doesNotExist());
    }

    @Test
    void withoutACvTheServiceGetsNoFileAndUsesTheAccountCv() throws Exception {
        when(applicationService.apply(eq(JOB), isNull(), eq("Hello"), any())).thenReturn(SUBMITTED);

        mockMvc.perform(multipart("/api/jobs/{uuid}/applications", JOB).param("coverLetter", "Hello"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cvFileName").value("cv.pdf"));
        verify(applicationService).apply(eq(JOB), isNull(), eq("Hello"), any());
    }

    @Test
    void aSecondApplicationIs409() throws Exception {
        when(applicationService.apply(eq(JOB), any(MultipartFile.class), isNull(), any()))
                .thenThrow(new EntityAlreadyExistsException("Application", "You have already applied for this job"));

        mockMvc.perform(multipart("/api/jobs/{uuid}/applications", JOB)
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf", PDF)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ApplicationAlreadyExists"));
    }

    @Test
    void aFileOverTheLimitIs413() throws Exception {
        when(applicationService.apply(eq(JOB), any(MultipartFile.class), isNull(), any()))
                .thenThrow(new MaxUploadSizeExceededException(5L * 1024 * 1024));

        mockMvc.perform(multipart("/api/jobs/{uuid}/applications", JOB)
                        .file(new MockMultipartFile("cv", "cv.pdf", "application/pdf", PDF)))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
    }

    // λίστες

    @Test
    void theStageFilterIsBoundFromTheQueryString() throws Exception {
        when(applicationService.getPostingApplications(eq(JOB), eq(ApplicationStatus.OFFERED), any(), any()))
                .thenReturn(new PageDTO<>(List.of(), 0, 20, 0, 0));

        mockMvc.perform(get("/api/jobs/{uuid}/applications", JOB).param("status", "OFFERED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/jobs/{uuid}/applications", JOB).param("status", "MAYBE"))
                .andExpect(status().isBadRequest());
    }

    // ενέργειες

    @Test
    void theCommentBodyIsOptional() throws Exception {
        when(applicationService.screen(eq(APP), isNull(), any())).thenReturn(SUBMITTED);
        when(applicationService.withdraw(eq(APP), eq("Found another job"), any())).thenReturn(SUBMITTED);

        mockMvc.perform(post("/api/applications/{uuid}/screen", APP)).andExpect(status().isOk());
        mockMvc.perform(post("/api/applications/{uuid}/withdraw", APP)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"comment\": \"Found another job\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void aRejectionWithoutACommentIs400() throws Exception {
        when(applicationService.reject(eq(APP), isNull(), any()))
                .thenThrow(new EntityInvalidArgumentException("Application", "Tell the candidate why"));

        mockMvc.perform(post("/api/applications/{uuid}/reject", APP))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ApplicationInvalidArgument"));
    }

    @Test
    void aTooLongCommentIsAValidationError() throws Exception {
        String comment = "x".repeat(1001);

        mockMvc.perform(post("/api/applications/{uuid}/offer", APP)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"comment\": \"" + comment + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.comment").exists());
    }

    @Test
    void anInterviewNeedsAFutureDate() throws Exception {
        mockMvc.perform(post("/api/applications/{uuid}/interviews", APP)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"scheduledAt\": \"2020-01-01T10:00:00Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.scheduledAt").value("The interview must be in the future"));
        mockMvc.perform(post("/api/applications/{uuid}/interviews", APP)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.scheduledAt").exists());
    }

    @Test
    void anInterviewIs201() throws Exception {
        when(applicationService.scheduleInterview(eq(APP), any(), any())).thenReturn(SUBMITTED);

        mockMvc.perform(post("/api/applications/{uuid}/interviews", APP)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scheduledAt\": \"2099-01-15T09:00:00Z\", \"location\": \"Room 1\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void twoOffersForTheLastOpeningAtOnceEndWith409() throws Exception {
        when(applicationService.makeOffer(eq(APP), isNull(), any()))
                .thenThrow(new ObjectOptimisticLockingFailureException("JobPosting", 1L));

        mockMvc.perform(post("/api/applications/{uuid}/offer", APP))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_CHANGE"));
    }

    // βιογραφικό

    @Test
    void theCvIsDownloadedAsAnAttachmentWithItsOriginalName() throws Exception {
        when(applicationService.getCv(eq(APP), any()))
                .thenReturn(new CvDownload("Μαρία CV.pdf", PDF.length, new ByteArrayResource(PDF)));

        mockMvc.perform(get("/api/applications/{uuid}/cv", APP))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.startsWith("attachment; filename=")))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("filename*=UTF-8''%CE%9C%CE%B1%CF%81%CE%AF%CE%B1%20CV.pdf")))
                .andExpect(content().bytes(PDF));
    }

    @Test
    void someoneElsesCvIs404() throws Exception {
        when(applicationService.getCv(eq(APP), any()))
                .thenThrow(new EntityNotFoundException("Application", "Application " + APP + " not found"));

        mockMvc.perform(get("/api/applications/{uuid}/cv", APP))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ApplicationNotFound"));
    }
}
