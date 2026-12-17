package tn.enit.crm.sales;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tn.enit.crm.sales.dto.SalesDtos.CustomerSummary;
import tn.enit.crm.sales.events.IdempotencyGuard;
import tn.enit.crm.sales.service.CustomerDirectory;

/** Intégration : PostgreSQL réel, Flyway, règles de transition, réception d'un CloudEvent. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class SalesIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7-alpine");

    @Autowired MockMvc mvc;
    @MockitoBean CustomerDirectory customers;   // remplace l'appel Dapr vers customer-service
    @MockitoBean IdempotencyGuard idempotency;  // remplace le state store Redis

    static RequestPostProcessor commercial() {
        return jwt().jwt(j -> j.subject("3")).authorities(new SimpleGrantedAuthority("ROLE_COMMERCIAL"));
    }

    @Test
    void fullPipelineUntilWon() throws Exception {
        when(customers.get(anyLong())).thenReturn(new CustomerSummary(2L, "Sfax Logistique"));
        String created = mvc.perform(post("/api/v1/opportunities").with(commercial()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Entrepôt connecté\",\"customerId\":2,\"amount\":12000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stage").value("NEW"))
                .andExpect(jsonPath("$.ownerId").value(3))
                .andReturn().getResponse().getContentAsString();
        String id = created.replaceAll(".*\"id\":(\\d+).*", "$1");

        mvc.perform(patch("/api/v1/opportunities/" + id + "/stage").with(commercial()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"WON\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Règle métier non respectée"));
        for (String stage : new String[] {"QUALIFIED", "PROPOSAL", "WON"}) {
            mvc.perform(patch("/api/v1/opportunities/" + id + "/stage").with(commercial()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"stage\":\"" + stage + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stage").value(stage));
        }
    }

    @Test
    void seedAndFilters() throws Exception {
        mvc.perform(get("/api/v1/opportunities").param("stage", "WON").with(commercial()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/leads").param("status", "NEW").with(commercial()))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void customerDeletedCloudEventAnonymizesOpportunities() throws Exception {
        String cloudEvent = """
                {"specversion":"1.0","id":"evt-gdpr-1","type":"crm.customer.deleted.v1","source":"customer-service",
                 "data":{"customerId":5,"reason":"GDPR_ERASURE"}}
                """;
        mvc.perform(post("/events/customer-deleted").contentType("application/cloudevents+json").content(cloudEvent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        mvc.perform(get("/api/v1/opportunities/5").with(commercial()))
                .andExpect(jsonPath("$.customerName").value("Client supprimé"));

        mvc.perform(post("/events/customer-deleted").contentType("application/cloudevents+json")
                        .content("{\"id\":\"evt-bad\",\"data\":{}}"))
                .andExpect(jsonPath("$.status").value("DROP"));
    }
}
