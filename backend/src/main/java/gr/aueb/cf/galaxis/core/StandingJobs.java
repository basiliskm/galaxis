package gr.aueb.cf.galaxis.core;

import gr.aueb.cf.galaxis.authentication.StandingUsers;
import gr.aueb.cf.galaxis.core.exceptions.AppGenericException;
import gr.aueb.cf.galaxis.model.CodeListValue;
import gr.aueb.cf.galaxis.model.Company;
import gr.aueb.cf.galaxis.model.EmploymentType;
import gr.aueb.cf.galaxis.model.ExperienceLevel;
import gr.aueb.cf.galaxis.model.JobPosting;
import gr.aueb.cf.galaxis.model.JobPostingDetails;
import gr.aueb.cf.galaxis.model.RecruiterProfile;
import gr.aueb.cf.galaxis.model.Role;
import gr.aueb.cf.galaxis.model.TechnologySkill;
import gr.aueb.cf.galaxis.model.User;
import gr.aueb.cf.galaxis.model.WorkMode;
import gr.aueb.cf.galaxis.repository.CodeListValueRepository;
import gr.aueb.cf.galaxis.repository.CompanyRepository;
import gr.aueb.cf.galaxis.repository.JobPostingRepository;
import gr.aueb.cf.galaxis.repository.RecruiterProfileRepository;
import gr.aueb.cf.galaxis.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static gr.aueb.cf.galaxis.model.EmploymentType.FULL_TIME;
import static gr.aueb.cf.galaxis.model.EmploymentType.INTERNSHIP;
import static gr.aueb.cf.galaxis.model.EmploymentType.PART_TIME;
import static gr.aueb.cf.galaxis.model.ExperienceLevel.JUNIOR;
import static gr.aueb.cf.galaxis.model.ExperienceLevel.LEAD;
import static gr.aueb.cf.galaxis.model.ExperienceLevel.MID;
import static gr.aueb.cf.galaxis.model.ExperienceLevel.SENIOR;
import static gr.aueb.cf.galaxis.model.WorkMode.HYBRID;
import static gr.aueb.cf.galaxis.model.WorkMode.ON_SITE;
import static gr.aueb.cf.galaxis.model.WorkMode.REMOTE;

// Αγγελίες επίδειξης (αίτημα χρήστη 14/12): πέντε φανταστικές εταιρείες με ανοιχτές αγγελίες, ώστε ο
// κατάλογος να μην είναι ποτέ άδειος στην ανάπτυξη, στο Docker και στην παρουσίαση. Κλείνουν μαζί με
// τους μόνιμους λογαριασμούς (STANDING_USERS=false). Μια εταιρεία που υπάρχει ήδη, με το ίδιο όνομα,
// δεν ξαναγράφεται, άρα ό,τι άλλαξε κάποιος στις αγγελίες της μένει.
@Component
@Order(1)
@RequiredArgsConstructor
@Slf4j
public class StandingJobs implements ApplicationRunner {

    record Firm(String name, String recruiter, String city, String size, List<String> sectors, String website,
                String description, List<Job> jobs) {
    }

    record Job(String title, String category, String city, WorkMode workMode, EmploymentType employmentType,
               ExperienceLevel level, Integer salaryMin, Integer salaryMax, int openings, Integer daysToApply,
               Map<String, Integer> technologies, String description) {
    }

    static final List<Firm> FIRMS = List.of(
            new Firm("Nebula Labs", "nebula", "CITY_ATHENS", "SIZE_51_200", List.of("SEC_SOFTWARE", "SEC_CONSULTING"),
                    "https://nebula-labs.example.com",
                    "A product studio that builds web platforms for clients across Europe.",
                    List.of(
                            new Job("Java Backend Developer", "CAT_BACKEND", "CITY_ATHENS", HYBRID, FULL_TIME, MID,
                                    32000, 42000, 2, 30,
                                    Map.of("TECH_JAVA", 6, "TECH_SPRING_BOOT", 5, "TECH_POSTGRESQL", 4, "TECH_DOCKER", 3),
                                    "Build and run the REST APIs of our client platforms with Spring Boot."),
                            new Job("Senior Full Stack Engineer (Angular / Spring)", "CAT_FULL_STACK", "CITY_ATHENS", HYBRID,
                                    FULL_TIME, SENIOR, 45000, 58000, 1, 21,
                                    Map.of("TECH_JAVA", 7, "TECH_ANGULAR", 7, "TECH_TYPESCRIPT", 6, "TECH_MYSQL", 5),
                                    "Own features end to end, from the Angular screens to the database."),
                            new Job("Junior Frontend Developer", "CAT_FRONTEND", "CITY_THESSALONIKI", ON_SITE, FULL_TIME,
                                    JUNIOR, 18000, 22000, 2, 14,
                                    Map.of("TECH_HTML_CSS", 4, "TECH_JAVASCRIPT", 3, "TECH_REACT", 2),
                                    "Learn from a senior team while you build React screens."),
                            new Job("Frontend Developer Intern", "CAT_FRONTEND", "CITY_ATHENS", ON_SITE, INTERNSHIP, JUNIOR,
                                    null, null, 3, 45,
                                    Map.of("TECH_HTML_CSS", 2, "TECH_JAVASCRIPT", 2),
                                    "Six months of paid internship for students and new graduates."))),
            new Firm("Orbit Pay", "orbitpay", "CITY_ATHENS", "SIZE_201_1000", List.of("SEC_FINTECH"),
                    "https://orbit-pay.example.com",
                    "Payments for online shops: checkout, cards and instant transfers.",
                    List.of(
                            new Job("Backend Engineer, Payments", "CAT_BACKEND", "CITY_ATHENS", HYBRID, FULL_TIME, SENIOR,
                                    50000, 65000, 1, 30,
                                    Map.of("TECH_KOTLIN", 6, "TECH_SPRING_BOOT", 6, "TECH_KAFKA", 4, "TECH_POSTGRESQL", 5),
                                    "Design the services that move money: idempotent, observable, fast."),
                            new Job("DevOps Engineer", "CAT_DEVOPS_CLOUD", null, REMOTE, FULL_TIME, MID,
                                    38000, 48000, 1, null,
                                    Map.of("TECH_KUBERNETES", 5, "TECH_AWS", 5, "TECH_DOCKER", 6, "TECH_LINUX", 5),
                                    "Keep our Kubernetes clusters and pipelines healthy, from anywhere in Greece."),
                            new Job("QA Automation Engineer", "CAT_QA_TESTING", "CITY_ATHENS", HYBRID, FULL_TIME, MID,
                                    28000, 36000, 1, 20,
                                    Map.of("TECH_TYPESCRIPT", 4, "TECH_JAVA", 3, "TECH_GIT", 4),
                                    "Automate the end-to-end tests of checkout and the merchant dashboard."),
                            new Job("Security Engineer", "CAT_CYBERSECURITY", "CITY_ATHENS", ON_SITE, FULL_TIME, SENIOR,
                                    52000, 70000, 1, 35,
                                    Map.of("TECH_LINUX", 6, "TECH_PYTHON", 5, "TECH_AWS", 4),
                                    "Threat modelling, PCI DSS and incident response for a payments company."))),
            new Firm("Comet Health", "comethealth", "CITY_THESSALONIKI", "SIZE_11_50", List.of("SEC_HEALTH", "SEC_SOFTWARE"),
                    "https://comet-health.example.com",
                    "Software for clinics: appointments, records and telemedicine.",
                    List.of(
                            new Job("Mobile Developer (Flutter)", "CAT_MOBILE", "CITY_THESSALONIKI", HYBRID, FULL_TIME, MID,
                                    30000, 38000, 1, 25,
                                    Map.of("TECH_FLUTTER", 5, "TECH_DART", 5, "TECH_GIT", 3),
                                    "Build the patient app on Android and iOS from one Flutter code base."),
                            new Job("Data Engineer", "CAT_DATA_AI", "CITY_THESSALONIKI", HYBRID, FULL_TIME, SENIOR,
                                    42000, 52000, 1, 40,
                                    Map.of("TECH_PYTHON", 6, "TECH_SQL", 6, "TECH_POSTGRESQL", 5),
                                    "Turn clinic data into reports that doctors trust."),
                            new Job("IT Support Specialist", "CAT_IT_SUPPORT", "CITY_LARISSA", ON_SITE, PART_TIME, JUNIOR,
                                    12000, 14000, 1, 15,
                                    Map.of("TECH_LINUX", 2),
                                    "Help the clinics of Thessaly with their devices and accounts, mornings only."),
                            new Job("UI/UX Designer", "CAT_UI_UX_DESIGN", null, REMOTE, FULL_TIME, MID,
                                    30000, 40000, 1, 30,
                                    Map.of("TECH_HTML_CSS", 4),
                                    "Design calm, accessible screens for patients of every age."))),
            new Firm("Pulsar Games", "pulsar", "CITY_PATRAS", "SIZE_11_50", List.of("SEC_GAMING", "SEC_MEDIA"),
                    "https://pulsar-games.example.com",
                    "An indie studio making multiplayer games for phones and browsers.",
                    List.of(
                            new Job("Game Backend Developer (Go)", "CAT_BACKEND", "CITY_PATRAS", HYBRID, FULL_TIME, MID,
                                    30000, 40000, 1, 30,
                                    Map.of("TECH_GO", 5, "TECH_REDIS", 4, "TECH_DOCKER", 3),
                                    "Real-time servers for matches with thousands of players."),
                            new Job("Lead Mobile Engineer", "CAT_MOBILE", "CITY_PATRAS", ON_SITE, FULL_TIME, LEAD,
                                    55000, 68000, 1, null,
                                    Map.of("TECH_SWIFT", 7, "TECH_KOTLIN", 7, "TECH_ANDROID", 6),
                                    "Lead a team of four that ships our games on iOS and Android."),
                            new Job("Full Stack Developer (Node / React)", "CAT_FULL_STACK", "CITY_HERAKLION", REMOTE,
                                    FULL_TIME, JUNIOR, 20000, 26000, 2, 28,
                                    Map.of("TECH_NODE_JS", 3, "TECH_REACT", 3, "TECH_MONGODB", 2),
                                    "The web portal of our games: profiles, leaderboards and the shop."))),
            new Firm("Quasar Cloud", "quasar", "CITY_HERAKLION", "SIZE_201_1000", List.of("SEC_TELECOM", "SEC_CONSULTING"),
                    "https://quasar-cloud.example.com",
                    "Cloud migrations and managed infrastructure for Greek businesses.",
                    List.of(
                            new Job("Cloud Engineer (Azure)", "CAT_DEVOPS_CLOUD", "CITY_HERAKLION", HYBRID, FULL_TIME, MID,
                                    32000, 42000, 2, 30,
                                    Map.of("TECH_AZURE", 5, "TECH_KUBERNETES", 4, "TECH_LINUX", 4),
                                    "Move our clients' systems to Azure and keep them running."),
                            new Job("Python Developer", "CAT_BACKEND", "CITY_CHANIA", ON_SITE, FULL_TIME, JUNIOR,
                                    19000, 24000, 1, 21,
                                    Map.of("TECH_PYTHON", 3, "TECH_DJANGO", 2, "TECH_SQL", 2),
                                    "Automation scripts and Django tools for our operations team."),
                            new Job(".NET Developer", "CAT_BACKEND", "CITY_THESSALONIKI", HYBRID, FULL_TIME, SENIOR,
                                    44000, 55000, 1, 40,
                                    Map.of("TECH_CSHARP", 7, "TECH_DOTNET", 7, "TECH_SQL_SERVER", 5),
                                    "Modernise a large .NET platform for a public sector client."),
                            new Job("Project Manager, Cloud Migrations", "CAT_PROJECT_MANAGEMENT", "CITY_ATHENS", HYBRID,
                                    FULL_TIME, LEAD, 48000, 60000, 1, 25,
                                    Map.of("TECH_AZURE", 3, "TECH_AWS", 3),
                                    "Plan and lead migrations with three engineering teams."),
                            new Job("AI Engineer (LLM applications)", "CAT_DATA_AI", null, REMOTE, FULL_TIME, SENIOR,
                                    50000, 65000, 1, 30,
                                    Map.of("TECH_PYTHON", 7, "TECH_CLAUDE", 5, "TECH_DOCKER", 4),
                                    "Build assistants on top of large language models for our clients."))));

    private final CompanyRepository companyRepository;
    private final UserRepository userRepository;
    private final RecruiterProfileRepository recruiterProfileRepository;
    private final JobPostingRepository postingRepository;
    private final CodeListValueRepository codeListValueRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Value("${app.standing-users.enabled:true}")
    private boolean enabled;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) throws AppGenericException {
        if (!enabled) {
            return;
        }
        LocalDate today = LocalDate.now(clock);
        for (Firm firm : FIRMS) {
            if (companyRepository.existsByNameIgnoreCase(firm.name())
                    || userRepository.existsByCredentialUsername(firm.recruiter())) {
                continue;
            }
            RecruiterProfile recruiter = createCompany(firm);
            for (Job job : firm.jobs()) {
                JobPosting posting = JobPosting.create(recruiter, details(job, today));
                posting.changeTechnologies(job.technologies().entrySet().stream()
                        .map(entry -> new TechnologySkill(value(entry.getKey()), entry.getValue()))
                        .toList());
                posting.publish(recruiter, today);
                postingRepository.save(posting);
            }
            log.info("Created the demo company {} with {} open jobs.", firm.name(), firm.jobs().size());
        }
    }

    private RecruiterProfile createCompany(Firm firm) {
        Company company = new Company(firm.name(), null, value(firm.city()), firm.description(), firm.website());
        company.changeProfile(new Company.Profile(firm.name(), firm.description(), null, firm.website(),
                firm.recruiter() + "@example.com", null, null, value(firm.city()), value(firm.size()),
                firm.sectors().stream().map(this::value).toList(), List.of()));
        companyRepository.save(company);

        // Ο Head of HR της εταιρείας, με τον κωδικό των μόνιμων λογαριασμών: μπαίνει κανείς και αλλάζει τις αγγελίες.
        User user = new User(firm.recruiter(), firm.recruiter() + ".hr@example.com",
                passwordEncoder.encode(StandingUsers.PASSWORD), firm.name(), "HR", Role.RECRUITER);
        userRepository.save(user);
        return recruiterProfileRepository.save(new RecruiterProfile(user, company, true));
    }

    private JobPostingDetails details(Job job, LocalDate today) {
        return new JobPostingDetails(job.title(), job.description(), value(job.category()),
                job.city() == null ? null : value(job.city()), job.workMode(), job.employmentType(), job.level(),
                job.salaryMin(), job.salaryMax(), job.openings(),
                job.daysToApply() == null ? null : today.plusDays(job.daysToApply()));
    }

    private CodeListValue value(String ucode) {
        return codeListValueRepository.findByUcode(ucode)
                .orElseThrow(() -> new IllegalStateException("No list value " + ucode + " for the demo jobs"));
    }
}
