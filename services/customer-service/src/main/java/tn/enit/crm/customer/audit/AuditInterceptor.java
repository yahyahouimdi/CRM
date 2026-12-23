package tn.enit.crm.customer.audit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.MDC;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Enregistre chaque accès aux données clients (/api/v1/customers/**, /api/v1/contacts/**),
 * y compris les accès REFUSÉS (403) : c'est la traçabilité exigée par le RGPD.
 */
@Component
public class AuditInterceptor implements HandlerInterceptor {

    private final AuditService audit;

    public AuditInterceptor(AuditService audit) {
        this.audit = audit;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        String pattern = (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern == null) {
            return;
        }
        @SuppressWarnings("unchecked")
        Map<String, String> vars = (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String resourceType = pattern.startsWith("/api/v1/contacts") ? "CONTACT" : "CUSTOMER";
        Long resourceId = vars != null && vars.get("id") != null ? parse(vars.get("id")) : null;

        Long actorId = null;
        String actorName = null;
        String roles = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            actorId = parse(jwt.getToken().getSubject());
            actorName = jwt.getToken().getClaimAsString("name");
            roles = jwt.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                    .map(a -> a.replaceFirst("^ROLE_", "")).sorted().collect(Collectors.joining(","));
        }
        // Un refus @PreAuthorize remonte en exception : le 403 n'est écrit qu'ensuite par Spring Security
        int status = ex instanceof AccessDeniedException ? HttpServletResponse.SC_FORBIDDEN : response.getStatus();
        audit.record(new AuditEntry(actorId, actorName, roles, action(request.getMethod(), pattern), resourceType,
                resourceId, request.getMethod(), status, MDC.get("trace_id")));
    }

    /** Action métier lisible à partir de la méthode HTTP et du motif d'URL. */
    static String action(String method, String pattern) {
        if (pattern.endsWith("/gdpr")) {
            return "GDPR_ERASURE";
        }
        boolean item = pattern.contains("{id}") && !pattern.endsWith("/contacts");
        return switch (method) {
            case "GET" -> item ? "READ" : "SEARCH";
            case "POST" -> "CREATE";
            case "PUT", "PATCH" -> "UPDATE";
            case "DELETE" -> "DELETE";
            default -> method;
        };
    }

    private static Long parse(String value) {
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
