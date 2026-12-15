package gr.aueb.cf.galaxis.repository;

import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApplicationRepository extends JpaRepository<Application, Long> {
    Optional<Application> findByUuid(UUID uuid);

    @EntityGraph(attributePaths = { "posting", "company", "candidate", "candidate.details", "candidate.credential" })
    Optional<Application> findDetailedByUuid(UUID uuid);

    boolean existsByPostingAndCandidate(JobPosting posting, User candidate);

    Optional<Application> findByPostingAndCandidate(JobPosting posting, User candidate);

    long countByPostingAndStatus(JobPosting posting, ApplicationStatus status);

    List<Application> findAllByPostingAndStatusIn(JobPosting posting, Collection<ApplicationStatus> statuses);

    List<Application> findAllByCandidateAndStatusIn(User candidate, Collection<ApplicationStatus> statuses);

    @EntityGraph(attributePaths = { "posting", "company", "candidate", "candidate.details", "candidate.credential" })
    Page<Application> findAllByCandidate(User candidate, Pageable pageable);

    @EntityGraph(attributePaths = { "posting", "company", "candidate", "candidate.details", "candidate.credential" })
    Page<Application> findAllByPosting(JobPosting posting, Pageable pageable);

    @EntityGraph(attributePaths = { "posting", "company", "candidate", "candidate.details", "candidate.credential" })
    Page<Application> findAllByPostingAndStatus(JobPosting posting, ApplicationStatus status, Pageable pageable);

    @Query("select a.status as status, count(a) as total from Application a "
            + "where a.posting = :posting group by a.status")
    List<StatusCount> countByStatus(@Param("posting") JobPosting posting);

    interface StatusCount {
        ApplicationStatus getStatus();
        long getTotal();
    }
}
