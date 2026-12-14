package gr.aueb.cf.galaxis;

import com.jayway.jsonpath.JsonPath;
import gr.aueb.cf.galaxis.authentication.StandingUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        // Base64 του "a-test-key-that-is-at-least-32-bytes-long!"
        "app.security.secret-key=YS10ZXN0LWtleS10aGF0LWlzLWF0LWxlYXN0LTMyLWJ5dGVzLWxvbmch",
        "app.security.jwt-expiration=600000",
        "app.admin.email=",
        "app.admin.password=",
        "app.storage.upload-dir=build/test-uploads"
})
class SalaryIntegrationTest {
    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = TestMySql.container();

    private static final String CALCULATE =
            "/api/salary/calculate?amount=20000&basis=GROSS&period=ANNUAL&payments=14&children=0&age=35";

    @Autowired private MockMvc mockMvc;

    private String admin;

    @BeforeEach
    void logInAsTheStandingAdmin() throws Exception {
        String body = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\": \"admin\", \"password\": \"%s\"}".formatted(StandingUsers.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        admin = "Bearer " + JsonPath.read(body, "$.token");
    }

    @Test
    void theAdminChecksTheDraftOf2026ActivatesItAndEveryoneCalculates() throws Exception {
        // Το V24 φέρνει το 2026 ανενεργό: ο υπολογιστής λέει ότι δεν υπάρχουν συντελεστές.
        mockMvc.perform(get("/api/salary/rates"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SalaryRatesNotFound"));
        mockMvc.perform(get("/api/salary/net").param("gross", "30000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        String draft = mockMvc.perform(get("/api/salary/years/2026").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.contributionCeiling").value(7761.94))
                .andExpect(jsonPath("$.brackets.length()").value(42))
                .andExpect(jsonPath("$.reductions.length()").value(6))
                .andReturn().getResponse().getContentAsString();

        String checked = draft
                .replace("\"sourceUrl\":null", "\"sourceUrl\":\"https://www.aade.gr\"")
                .replace("\"checkedOn\":null", "\"checkedOn\":\"2026-12-11\"");
        mockMvc.perform(put("/api/salary/years/2026").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(checked))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkedOn").value("2026-12-11"))
                .andExpect(jsonPath("$.brackets.length()").value(42));
        mockMvc.perform(put("/api/salary/years/2026/active").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(get(CALCULATE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taxYear").value(2026))
                .andExpect(jsonPath("$.sourceUrl").value("https://www.aade.gr"))
                .andExpect(jsonPath("$.netAnnual").value(15631.28))
                .andExpect(jsonPath("$.netPerPayment").value(1116.52))
                .andExpect(jsonPath("$.brackets.length()").value(6));
        mockMvc.perform(get("/api/salary/calculate?amount=1116.52&basis=NET&period=MONTHLY&payments=14&children=0&age=35"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.netPerPayment").value(1116.52));
        mockMvc.perform(get("/api/salary/net").param("gross", "20000", "20000", "40000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].netPerPayment").value(1116.52));

        // Νέο έτος από το προηγούμενο: μπαίνει ανενεργό, και το 2026 μένει αυτό που βλέπει ο κόσμος.
        String next = checked.replace("\"taxYear\":2026", "\"taxYear\":2027");
        mockMvc.perform(post("/api/salary/years").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(next))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(false));
        mockMvc.perform(post("/api/salary/years").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(next))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SalaryRatesAlreadyExists"));
        mockMvc.perform(put("/api/salary/years/2027/active").header("Authorization", admin))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/salary/years").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].taxYear").value(2027))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[1].active").value(false));
        mockMvc.perform(delete("/api/salary/years/2027/active").header("Authorization", admin))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/salary/rates")).andExpect(status().isNotFound());
    }

    @Test
    void wrongRatesAndWrongInputAreRefused() throws Exception {
        String noGeneralScale = """
                {"taxYear": 2030, "employeePct": 13.37, "employerPct": 21.79, "contributionCeiling": 7761.94,
                 "brackets": [{"maxAge": 25, "children": 0, "upTo": null, "ratePct": 10}],
                 "reductions": [{"children": 0, "amount": 777}]}""";
        mockMvc.perform(post("/api/salary/years").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(noGeneralScale))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SalaryRatesInvalidArgument"));

        mockMvc.perform(get("/api/salary/calculate?amount=-5&basis=GROSS&period=ANNUAL&payments=14&children=0&age=35"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/salary/calculate?amount=2000&basis=GROSS&period=MONTHLY&payments=13&children=0&age=35"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyTheAdminSeesAndChangesTheYears() throws Exception {
        mockMvc.perform(get("/api/salary/years")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/salary/years/2026/active")).andExpect(status().isUnauthorized());
    }
}
