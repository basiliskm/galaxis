package gr.aueb.cf.galaxis.api;

import gr.aueb.cf.galaxis.authentication.CustomUserDetailsService;
import gr.aueb.cf.galaxis.authentication.JwtService;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidStateException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotAuthorizedException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.core.filters.JobFilters;
import gr.aueb.cf.galaxis.dto.JobPostingReadOnlyDTO;
import gr.aueb.cf.galaxis.dto.PageDTO;
import gr.aueb.cf.galaxis.dto.UserSummaryDTO;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import gr.aueb.cf.galaxis.model.WorkMode;
import gr.aueb.cf.galaxis.service.IJobPostingService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(JobPostingRestController.class)
@AutoConfigureMockMvc(addFilters = false)
class JobPostingRestControllerTest {
    @Autowired private MockMvc mockMvc;

    @MockitoBean private IJobPostingService jobPostingService;
    @MockitoBean private JwtService jwtService;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    private static final UUID JOB = UUID.fromString("0b3c3a8e-0000-4000-8000-000000000001");

    private static final JobPostingReadOnlyDTO JAVA = new JobPostingReadOnlyDTO(
            JOB.toString(), "Java developer", "Spring Boot and MySQL", 1L, "Acme", null, 1L, "Backend", "Backend", 2L, "Athens",
            "Αθήνα", "HYBRID", "FULL_TIME", "MID", 30_000, 40_000, 2, LocalDate.of(2027, 1, 31), "OPEN", true, false,
            new UserSummaryDTO("8f6c1c1e-0000-4000-8000-000000000001", "Anna Recruiter"),
            Instant.parse("2026-12-08T10:00:00Z"), List.of(), null);

    private static final String VALID_JOB = """
            {"title": "Java developer", "description": "Spring Boot and MySQL", "categoryId": 1,
             "cityId": 2, "workMode": "HYBRID", "employmentType": "FULL_TIME", "experienceLevel": "MID",
             "salaryMin": 30000, "salaryMax": 40000, "openings": 2, "applicationDeadline": "2027-01-31"}
            """;

    @Test
    void filtersAndPagingAreBoundFromTheQueryString() throws Exception {
        when(jobPostingService.getJobs(any(), any(), any())).thenReturn(new PageDTO<>(List.of(JAVA), 0, 5, 1, 1));

        mockMvc.perform(get("/api/jobs")
                        .param("q", "java").param("categoryId", "1").param("categoryId", "4").param("workMode", "REMOTE")
                        .param("workMode", "HYBRID").param("experienceLevel", "SENIOR").param("cityId", "7")
                        .param("sectorId", "9").param("withSalary", "true").param("sort", "salaryMax,desc")
                        .param("mine", "true").param("page", "0").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Java developer"))
                .andExpect(jsonPath("$.content[0].companyName").value("Acme"))
                .andExpect(jsonPath("$.content[0].applicationDeadline").value("2027-01-31"))
                .andExpect(jsonPath("$.totalElements").value(1));

        ArgumentCaptor<JobFilters> filters = ArgumentCaptor.forClass(JobFilters.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(jobPostingService).getJobs(filters.capture(), pageable.capture(), any());
        assertThat(filters.getValue().q()).isEqualTo("java");
        assertThat(filters.getValue().categoryId()).containsExactly(1L, 4L);
        assertThat(filters.getValue().workMode()).containsExactly(WorkMode.REMOTE, WorkMode.HYBRID);
        assertThat(filters.getValue().experienceLevel()).containsExactly(ExperienceLevel.SENIOR);
        assertThat(filters.getValue().cityId()).isEqualTo(7L);
        assertThat(filters.getValue().sectorId()).containsExactly(9L);
        assertThat(filters.getValue().withSalary()).isTrue();
        assertThat(pageable.getValue().getSort().getOrderFor("salaryMax")).isNotNull();
        assertThat(filters.getValue().mine()).isTrue();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
    }

    @Test
    void aNewPostingIs201() throws Exception {
        when(jobPostingService.createJob(any(), any())).thenReturn(JAVA);

        mockMvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON).content(VALID_JOB))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.uuid").value(JOB.toString()));
    }

    @Test
    void everyInvalidFieldIsReportedByName() throws Exception {
        String invalid = """
                {"title": "", "description": "D", "categoryId": 1, "employmentType": "FULL_TIME",
                 "salaryMin": -1, "openings": 0}
                """;

        mockMvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors.workMode").exists())
                .andExpect(jsonPath("$.errors.salaryMin").exists())
                .andExpect(jsonPath("$.errors.openings").exists());
        verify(jobPostingService, never()).createJob(any(), any());
    }

    @Test
    void aPostingYouMayNotSeeIs404() throws Exception {
        when(jobPostingService.getJob(eq(JOB), any()))
                .thenThrow(new EntityNotFoundException("JobPosting", "Job posting " + JOB + " not found"));

        mockMvc.perform(get("/api/jobs/{uuid}", JOB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JobPostingNotFound"));
    }

    @Test
    void anotherCompanysPostingIs403() throws Exception {
        when(jobPostingService.updateJob(eq(JOB), any(), any()))
                .thenThrow(new EntityNotAuthorizedException("JobPosting", "Only recruiters of the company"));

        mockMvc.perform(put("/api/jobs/{uuid}", JOB).contentType(MediaType.APPLICATION_JSON).content(VALID_JOB))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("JobPostingNotAuthorized"));
    }

    @Test
    void publishingAPostingThatIsNotADraftIs409() throws Exception {
        when(jobPostingService.publishJob(eq(JOB), any()))
                .thenThrow(new EntityInvalidStateException("JobPosting", "Only a draft job posting can be published"));

        mockMvc.perform(post("/api/jobs/{uuid}/publish", JOB))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("JobPostingInvalidState"));
    }

    @Test
    void aConcurrentChangeIs409AndNot500() throws Exception {
        when(jobPostingService.updateJob(eq(JOB), any(), any()))
                .thenThrow(new ObjectOptimisticLockingFailureException(JobPosting.class, 1L));

        mockMvc.perform(put("/api/jobs/{uuid}", JOB).contentType(MediaType.APPLICATION_JSON).content(VALID_JOB))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_CHANGE"));
    }

    @Test
    void deletingADraftIs204() throws Exception {
        mockMvc.perform(delete("/api/jobs/{uuid}", JOB)).andExpect(status().isNoContent());

        verify(jobPostingService).deleteJob(eq(JOB), any());
    }
}
