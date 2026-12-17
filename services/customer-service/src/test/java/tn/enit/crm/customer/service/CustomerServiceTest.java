package tn.enit.crm.customer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import tn.enit.crm.customer.domain.Contact;
import tn.enit.crm.customer.domain.Customer;
import tn.enit.crm.customer.dto.CustomerDtos.ContactRequest;
import tn.enit.crm.customer.dto.CustomerDtos.CustomerRequest;
import tn.enit.crm.customer.events.EventPublisher;
import tn.enit.crm.customer.repository.ContactRepository;
import tn.enit.crm.customer.repository.CustomerRepository;
import tn.enit.crm.customer.service.CustomerService.CustomerDeleted;
import tn.enit.crm.customer.service.CustomerService.DeletionReason;
import tn.enit.crm.customer.web.NotFoundException;

class CustomerServiceTest {

    CustomerRepository customers = mock(CustomerRepository.class);
    ContactRepository contacts = mock(ContactRepository.class);
    EventPublisher events = mock(EventPublisher.class);
    SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    CustomerService service = new CustomerService(customers, contacts, events, metrics);

    static Customer customer(long id, String name) {
        Customer c = new Customer(name, 3L);
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }

    static CustomerRequest request(String name, Long owner) {
        return new CustomerRequest(name, "Informatique", null, "contact@acme.example", "+216 71 000 000",
                null, "Tunis", "Tunisie", owner);
    }

    @Test
    void createDefaultsOwnerToCurrentUserPublishesEventAndCountsMetric() {
        when(customers.save(any(Customer.class))).thenAnswer(inv -> {
            Customer c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", 10L);
            return c;
        });

        var created = service.create(request("  Acme  ", null), 4L);

        assertThat(created.name()).isEqualTo("Acme");
        assertThat(created.ownerId()).isEqualTo(4L);
        verify(events).publish(eq(CustomerService.TOPIC_CREATED), eq("customer/10"), any());
        assertThat(metrics.counter("crm_customers_created").count()).isEqualTo(1);
    }

    @Test
    void createWithoutAnyOwnerIsRejected() {
        assertThatThrownBy(() -> service.create(request("Acme", null), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updatePublishesUpdatedEvent() {
        Customer c = customer(1, "Ancien nom");
        when(customers.findById(1L)).thenReturn(Optional.of(c));

        var updated = service.update(1L, request("Nouveau nom", 4L));

        assertThat(updated.name()).isEqualTo("Nouveau nom");
        assertThat(updated.ownerId()).isEqualTo(4L);
        verify(events).publish(eq(CustomerService.TOPIC_UPDATED), eq("customer/1"), any());
    }

    @Test
    void gdprDeletePublishesDeletedEventWithReason() {
        Customer c = customer(5, "Client RGPD");
        when(customers.findById(5L)).thenReturn(Optional.of(c));

        service.delete(5L, DeletionReason.GDPR_ERASURE, 2L);

        verify(customers).delete(c);
        verify(events).publish(eq(CustomerService.TOPIC_DELETED), eq("customer/5"),
                argThat(p -> p instanceof CustomerDeleted d && d.reason().equals("GDPR_ERASURE")
                        && d.requestedBy() == 2L));
    }

    @Test
    void missingCustomerGives404() {
        when(customers.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(99L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.listContacts(99L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void searchTrimsBlankQueryToNull() {
        when(customers.search(null, null, PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(customer(1, "A")), PageRequest.of(0, 20), 1));

        var page = service.search("   ", null, PageRequest.of(0, 20));

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.content()).extracting("name").containsExactly("A");
    }

    @Test
    void contactLifecycle() {
        Customer c = customer(1, "A");
        when(customers.findById(1L)).thenReturn(Optional.of(c));
        when(contacts.save(any(Contact.class))).thenAnswer(inv -> {
            Contact ct = inv.getArgument(0);
            ReflectionTestUtils.setField(ct, "id", 7L);
            return ct;
        });

        var added = service.addContact(1L, new ContactRequest(" Ali ", " Ben ", "ali@a.example", null, "DSI"));
        assertThat(added.firstName()).isEqualTo("Ali");
        assertThat(c.getContacts()).hasSize(1);

        Contact stored = c.getContacts().getFirst();
        when(contacts.findById(7L)).thenReturn(Optional.of(stored));
        assertThat(service.updateContact(7L, new ContactRequest("Ali", "Ben Ali", null, null, null)).lastName())
                .isEqualTo("Ben Ali");

        when(contacts.findByCustomerIdOrderByLastNameAsc(1L)).thenReturn(List.of(stored));
        assertThat(service.listContacts(1L)).hasSize(1);

        service.deleteContact(7L);
        assertThat(c.getContacts()).isEmpty();
        verify(contacts).delete(stored);
    }
}
