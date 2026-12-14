package gr.aueb.cf.galaxis.dto;

import java.time.Instant;
import java.util.List;

public record ApplicationReadOnlyDTO(
        String uuid,
        String postingUuid,
        String postingTitle,
        String postingStatus,
        Long companyId,
        String companyName,
        UserSummaryDTO candidate,
        String candidateEmail,
        String candidateGithub,
        CodeListValueDTO candidateCity,
        List<TechnologySkillDTO> candidateTechnologies,
        List<TechnologySkillDTO> postingTechnologies,
        String status,
        String coverLetter,
        String cvFileName,
        long cvSizeBytes,
        List<StatusChangeDTO> history,
        List<InterviewReadOnlyDTO> interviews,
        List<String> availableActions,
        Instant submittedAt
) {
}
