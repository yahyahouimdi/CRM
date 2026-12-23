package tn.enit.crm.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tn.enit.crm.customer.events.OutboxRepository;

/** Intégration : PostgreSQL réel (Testcontainers), Flyway (schéma + seed), sécurité, outbox. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class CustomerIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7-alpine");

    @Autowired MockMvc mvc;
    @Autowired OutboxRepository outbox;

    static RequestPostProcessor as(String role, String userId) {
        return jwt().jwt(j -> j.subject(userId)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test
    void seedIsLoadedAndSearchIsPaginated() throws Exception {
        mvc.perform(get("/api/v1/customers").param("q", "sfax").with(as("COMMERCIAL", "3")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].name").value("Sfax Logistique"));
        mvc.perform(get("/api/v1/customers").param("size", "2").with(as("COMMERCIAL", "3")))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    /**
     * Régression constatée sur Kubernetes : après 5 exécutions, le pilote PostgreSQL passe en
     * requête préparée côté serveur et un paramètre de recherche null était typé bytea
     * ({@code function lower(bytea) does not exist}). On répète donc la liste sans filtre.
     */
    @Test
    void listingWithoutFilterSurvivesServerSidePreparedStatements() throws Exception {
        for (int i = 0; i < 8; i++) {
            mvc.perform(get("/api/v1/customers").param("size", "1").with(as("COMMERCIAL", "3")))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/v1/customers").param("q", "%_").with(as("COMMERCIAL", "3")))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void createCustomerWritesOutboxEvent() throws Exception {
        long before = outbox.countByPublishedAtIsNull();
        mvc.perform(post("/api/v1/customers").with(as("COMMERCIAL", "4")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nouvelle Société\",\"city\":\"Sousse\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ownerId").value(4));
        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(before + 1);
    }

    @Test
    void onlyManagerOrAdminCanDelete() throws Exception {
        mvc.perform(delete("/api/v1/customers/4").with(as("COMMERCIAL", "3"))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/customers/4/gdpr").with(as("MANAGER", "2"))).andExpect(status().isAccepted());
        mvc.perform(get("/api/v1/customers/4").with(as("MANAGER", "2")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://crm.local/problems/not-found"));
    }

    @Test
    void invalidPayloadAndAnonymousAreRejected() throws Exception {
        mvc.perform(post("/api/v1/customers").with(as("ADMIN", "1")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"email\":\"pas-un-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.email").exists());
        mvc.perform(get("/api/v1/customers")).andExpect(status().isUnauthorized());
    }

    @Test
    void contactsOfSeededCustomer() throws Exception {
        mvc.perform(get("/api/v1/customers/1/contacts").with(as("COMMERCIAL", "3")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void accessesToCustomerDataAreAudited() throws Exception {
        mvc.perform(get("/api/v1/customers/2").with(as("COMMERCIAL", "3"))).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/customers/2").with(as("COMMERCIAL", "3"))).andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/audit").param("customerId", "2").with(as("COMMERCIAL", "3")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/audit").param("customerId", "2").with(as("ADMIN", "1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("DELETE"))
                .andExpect(jsonPath("$[0].httpStatus").value(403))
                .andExpect(jsonPath("$[0].actorId").value(3))
                .andExpect(jsonPath("$[1].action").value("READ"))
                .andExpect(jsonPath("$[1].actorRoles").value("COMMERCIAL"));
    }
}
