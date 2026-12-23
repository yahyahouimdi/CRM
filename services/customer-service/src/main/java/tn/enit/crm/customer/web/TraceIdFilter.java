package tn.enit.crm.customer.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Place l'identifiant de corrélation dans le MDC ({@code trace_id}) pour qu'il apparaisse dans
 * chaque log JSON. Il est lu dans l'en-tête W3C {@code traceparent} propagé par Envoy (Istio)
 * et par Dapr ; à défaut, un identifiant est généré.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    static final String MDC_KEY = "trace_id";
    /** En-tête W3C complet, recopié dans l'outbox pour prolonger la trace jusqu'aux consommateurs. */
    public static final String MDC_TRACEPARENT = "traceparent";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = extractTraceId(request.getHeader("traceparent"));
        MDC.put(MDC_KEY, traceId);
        String traceparent = request.getHeader("traceparent");
        if (traceparent != null) {
            MDC.put(MDC_TRACEPARENT, traceparent);
        }
        response.setHeader("X-Trace-Id", traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
            MDC.remove(MDC_TRACEPARENT);
        }
    }

    /** Format traceparent : version-traceid(32 hex)-spanid(16 hex)-flags. */
    static String extractTraceId(String traceparent) {
        if (traceparent != null) {
            String[] parts = traceparent.split("-");
            if (parts.length == 4 && parts[1].length() == 32) {
                return parts[1];
            }
        }
        return UUID.randomUUID().toString().replace("-", "");
    }
}
