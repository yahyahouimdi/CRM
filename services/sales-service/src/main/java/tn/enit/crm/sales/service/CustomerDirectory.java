package tn.enit.crm.sales.service;

import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tn.enit.crm.sales.dto.SalesDtos.CustomerSummary;
import tn.enit.crm.sales.events.DaprClient;

/**
 * Accès aux clients via Dapr service invocation vers customer-service (pas d'accès à sa base).
 * Le JWT de l'utilisateur courant est propagé.
 */
@Component
public class CustomerDirectory {

    static final String APP_ID = "customer-service";

    private final DaprClient dapr;

    public CustomerDirectory(DaprClient dapr) {
        this.dapr = dapr;
    }

    public CustomerSummary get(Long customerId) {
        try {
            return dapr.invokeGet(APP_ID, "api/v1/customers/" + customerId, CustomerSummary.class, currentAuthorization());
        } catch (HttpClientErrorException.NotFound e) {
            throw new IllegalArgumentException("Le client " + customerId + " n'existe pas");
        }
    }

    private static String currentAuthorization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest().getHeader("Authorization");
        }
        return null;
    }
}
