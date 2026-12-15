package gr.aueb.cf.galaxis.repository;

import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, Long> {
    @EntityGraph(attributePaths = { "details", "details.employmentStatus", "details.city", "jobCategories",
            "jobCategories.jobCategory", "technologies", "technologies.technology", "credential", "roles",
            "recruiterProfile", "recruiterProfile.company" })
    Optional<User> findByUuid(UUID uuid);

    @EntityGraph(attributePaths = { "details", "credential" })
    Optional<User> findByCredentialUsername(String username);

    @EntityGraph(attributePaths = { "details", "credential" })
    Optional<User> findByDetailsEmail(String email);

    boolean existsByDetailsEmail(String email);

    boolean existsByCredentialUsername(String username);

    boolean existsByRolesRole(Role role);

    @EntityGraph(attributePaths = { "details", "credential" })
    Page<User> findAllByRolesRole(Role role, Pageable pageable);

    // Χωρίς τους διαγραμμένους λογαριασμούς, που δεν έχουν user_details.
    @EntityGraph(attributePaths = { "details", "credential" })
    @Query("SELECT u FROM User u JOIN u.details d WHERE u.id <> :id")
    Page<User> findAllByIdNot(@Param("id") Long id, Pageable pageable);

    // Το text έρχεται σε πεζά, με τα % και _ ήδη μαρκαρισμένα με !.
    @EntityGraph(attributePaths = { "details", "credential" })
    @Query("""
            SELECT u FROM User u JOIN u.credential c JOIN u.details d
            WHERE u.id <> :systemId
              AND (:role IS NULL OR EXISTS (SELECT r FROM UserRole r WHERE r.user = u AND r.role = :role))
              AND (LOWER(u.firstname) LIKE :text ESCAPE '!' OR LOWER(u.lastname) LIKE :text ESCAPE '!'
                   OR LOWER(CONCAT(u.firstname, ' ', u.lastname)) LIKE :text ESCAPE '!'
                   OR c.username LIKE :text ESCAPE '!' OR d.email LIKE :text ESCAPE '!')
            """)
    Page<User> search(@Param("systemId") Long systemId, @Param("role") Role role, @Param("text") String text,
                      Pageable pageable);
}
