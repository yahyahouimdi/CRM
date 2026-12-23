package tn.enit.crm.customer.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OutboxRelayTest {

    OutboxRepository repo = mock(OutboxRepository.class);
    DaprClient dapr = mock(DaprClient.class);
    OutboxRelay relay = new OutboxRelay(repo, dapr, JsonMapper.builder().build(), "test-service", 10);

    @Test
    void buildsCloudEventKeepingOutboxIdAsEventId() {
        OutboxEvent e = new OutboxEvent("crm-events", "crm.test.created", "thing/1", "{\"thingId\":1}");

        Map<String, Object> ce = relay.toCloudEvent(e);

        assertThat(ce).containsEntry("id", e.getId().toString())
                .containsEntry("type", "crm.test.created.v1")
                .containsEntry("source", "test-service")
                .containsEntry("subject", "thing/1")
                .containsEntry("specversion", "1.0");
        assertThat(ce.get("data").toString()).contains("thingId");
    }

    @Test
    void marksPublishedOnSuccess() {
        OutboxEvent e = new OutboxEvent("crm-events", "crm.test.created", "thing/1", "{}");
        when(repo.lockNextBatch(10)).thenReturn(List.of(e));

        relay.relay();

        verify(dapr).publishCloudEvent(eq("crm-events"), eq("crm.test.created"), anyMap(), eq("thing/1"), any());
        assertThat(e.getPublishedAt()).isNotNull();
    }

    @Test
    void stopsAtFirstFailureToKeepOrderAndRetriesLater() {
        OutboxEvent first = new OutboxEvent("crm-events", "t1", "a/1", "{}");
        OutboxEvent second = new OutboxEvent("crm-events", "t2", "a/1", "{}");
        when(repo.lockNextBatch(10)).thenReturn(List.of(first, second));
        doThrow(new IllegalStateException("sidecar indisponible"))
                .when(dapr).publishCloudEvent(eq("crm-events"), eq("t1"), anyMap(), any(), any());

        relay.relay();

        assertThat(first.getPublishedAt()).isNull();
        assertThat(first.getAttempts()).isEqualTo(1);
        verify(dapr, never()).publishCloudEvent(eq("crm-events"), eq("t2"), anyMap(), any(), any());
    }

    @Test
    void forwardsOriginalTraceparentToDapr() {
        String tp = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
        OutboxEvent e = new OutboxEvent("crm-events", "crm.test.created", "thing/1", "{}", tp);
        when(repo.lockNextBatch(10)).thenReturn(List.of(e));

        relay.relay();

        verify(dapr).publishCloudEvent(eq("crm-events"), eq("crm.test.created"), anyMap(), eq("thing/1"), eq(tp));
    }
}
