package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.TestMySql;
import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.repository.CompanyRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Κάθε εταιρεία κρατά τουλάχιστον έναν ενεργό Head of HR, και όταν δύο αλλαγές έρχονται μαζί (V35, docs/02 §31).
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        // Base64 του "a-test-key-that-is-at-least-32-bytes-long!"
        "app.security.secret-key=YS10ZXN0LWtleS10aGF0LWlzLWF0LWxlYXN0LTMyLWJ5dGVzLWxvbmch",
        "app.security.jwt-expiration=600000",
        "app.admin.email=",
        "app.admin.password=",
        "app.storage.upload-dir=build/test-uploads"
})
class ConcurrentHeadOfHrTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    @Autowired private IUserService userService;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private CompanyRepository companyRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RecruiterProfileRepository recruiterProfileRepository;

    private Company acme;
    private User anna;
    private User nikos;

    @BeforeEach
    void setUp() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            acme = companyRepository.save(new Company("Acme " + run, null, null));
            anna = hr("anna", run);
            nikos = hr("nikos", run);
        });
    }

    private User hr(String name, String run) {
        User user = userRepository.save(new User(name + "-" + run, name + "-" + run + "@acme.example", "x",
                name, "HR", Role.RECRUITER));
        recruiterProfileRepository.save(new RecruiterProfile(user, acme, true));
        return user;
    }

    @Test
    void twoHeadsOfHrRemovingEachOtherAtTheSameTimeLeaveOne() throws Exception {
        CyclicBarrier bothChecked = new CyclicBarrier(2);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        List<Future<?>> results = new ArrayList<>();
        try {
            for (User[] pair : List.of(new User[] { anna, nikos }, new User[] { nikos, anna })) {
                User actor = pair[0];
                User other = pair[1];
                results.add(threads.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    try {
                        userService.setHr(acme.getId(), other.getUuid(), false, actor);
                        // και οι δύο έχουν δει τον άλλον ως Head of HR πριν κάνει commit ο πρώτος
                        bothChecked.await(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })));
            }

            int succeeded = 0;
            List<Throwable> failures = new ArrayList<>();
            for (Future<?> result : results) {
                try {
                    result.get(30, TimeUnit.SECONDS);
                    succeeded++;
                } catch (ExecutionException e) {
                    failures.add(e.getCause());
                }
            }

            assertThat(succeeded).isEqualTo(1);
            assertThat(failures).singleElement().isInstanceOf(OptimisticLockingFailureException.class);
            assertThat(headsOfHr()).isEqualTo(1);
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void oneAfterTheOtherTheLastHeadOfHrStays() throws Exception {
        userService.setHr(acme.getId(), nikos.getUuid(), false, anna);

        assertThatThrownBy(() -> userService.setHr(acme.getId(), anna.getUuid(), false, anna))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("at least one active Head of HR");
        assertThat(headsOfHr()).isEqualTo(1);
    }

    private long headsOfHr() {
        return new TransactionTemplate(transactionManager).execute(status ->
                recruiterProfileRepository.findAllByCompanyOrderByIdAsc(acme).stream()
                        .filter(RecruiterProfile::isHr).count());
    }
}
