package tn.enit.crm.customer.audit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AuditInterceptorTest {

    @Test
    void mapsHttpCallsToBusinessActions() {
        assertThat(AuditInterceptor.action("GET", "/api/v1/customers")).isEqualTo("SEARCH");
        assertThat(AuditInterceptor.action("GET", "/api/v1/customers/{id}")).isEqualTo("READ");
        assertThat(AuditInterceptor.action("GET", "/api/v1/customers/{id}/contacts")).isEqualTo("SEARCH");
        assertThat(AuditInterceptor.action("POST", "/api/v1/customers")).isEqualTo("CREATE");
        assertThat(AuditInterceptor.action("PUT", "/api/v1/customers/{id}")).isEqualTo("UPDATE");
        assertThat(AuditInterceptor.action("DELETE", "/api/v1/customers/{id}")).isEqualTo("DELETE");
        assertThat(AuditInterceptor.action("DELETE", "/api/v1/customers/{id}/gdpr")).isEqualTo("GDPR_ERASURE");
    }
}
