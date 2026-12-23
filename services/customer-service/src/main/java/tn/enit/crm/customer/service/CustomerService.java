package tn.enit.crm.customer.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.crm.customer.domain.Contact;
import tn.enit.crm.customer.domain.Customer;
import tn.enit.crm.customer.dto.CustomerDtos.ContactRequest;
import tn.enit.crm.customer.dto.CustomerDtos.ContactResponse;
import tn.enit.crm.customer.dto.CustomerDtos.CustomerRequest;
import tn.enit.crm.customer.dto.CustomerDtos.CustomerResponse;
import tn.enit.crm.customer.dto.CustomerDtos.PageResponse;
import tn.enit.crm.customer.events.EventPublisher;
import tn.enit.crm.customer.repository.ContactRepository;
import tn.enit.crm.customer.repository.CustomerRepository;
import tn.enit.crm.customer.web.NotFoundException;

/**
 * Logique métier des clients et contacts. Chaque modification d'un client publie un
 * événement ({@code crm.customer.*}) via l'outbox, dans la même transaction.
 */
@Service
public class CustomerService {

    public static final String TOPIC_CREATED = "crm.customer.created";
    public static final String TOPIC_UPDATED = "crm.customer.updated";
    public static final String TOPIC_DELETED = "crm.customer.deleted";

    /** Motif de suppression transmis dans {@code crm.customer.deleted}. */
    public enum DeletionReason { DELETED, GDPR_ERASURE }

    private final CustomerRepository customers;
    private final ContactRepository contacts;
    private final EventPublisher events;
    private final Counter createdCounter;

    public CustomerService(CustomerRepository customers, ContactRepository contacts, EventPublisher events,
                           MeterRegistry metrics) {
        this.customers = customers;
        this.contacts = contacts;
        this.events = events;
        // Métrique métier exposée à Prometheus : crm_customer_creations_total (un nom finissant
        // par « _created » est réservé par OpenMetrics : il serait exposé en crm_customers_total)
        this.createdCounter = Counter.builder("crm_customer_creations")
                .description("Nombre de clients créés").register(metrics);
    }

    @Transactional(readOnly = true)
    public PageResponse<CustomerResponse> search(String q, Long ownerId, Pageable pageable) {
        return PageResponse.of(customers.search(likePattern(q), ownerId, pageable).map(CustomerResponse::from));
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(Long id) {
        return CustomerResponse.from(find(id));
    }

    @Transactional
    public CustomerResponse create(CustomerRequest r, Long currentUserId) {
        Long owner = r.ownerId() != null ? r.ownerId() : currentUserId;
        if (owner == null) {
            throw new IllegalArgumentException("Le commercial responsable (ownerId) est obligatoire");
        }
        Customer c = new Customer(r.name().trim(), owner);
        apply(c, r);
        c = customers.save(c);
        events.publish(TOPIC_CREATED, subject(c), CustomerChanged.of(c));
        createdCounter.increment();
        return CustomerResponse.from(c);
    }

    @Transactional
    public CustomerResponse update(Long id, CustomerRequest r) {
        Customer c = find(id);
        apply(c, r);
        events.publish(TOPIC_UPDATED, subject(c), CustomerChanged.of(c));
        return CustomerResponse.from(c);
    }

    /**
     * Supprime le client et ses contacts, puis publie {@code crm.customer.deleted}.
     * Avec {@link DeletionReason#GDPR_ERASURE} (droit à l'oubli), chaque service consommateur
     * purge ou anonymise ses propres données liées à ce client.
     */
    @Transactional
    public void delete(Long id, DeletionReason reason, Long requestedBy) {
        Customer c = find(id);
        customers.delete(c);
        events.publish(TOPIC_DELETED, subject(c), new CustomerDeleted(id, reason.name(), requestedBy, Instant.now()));
    }

    @Transactional(readOnly = true)
    public List<ContactResponse> listContacts(Long customerId) {
        find(customerId);
        return contacts.findByCustomerIdOrderByLastNameAsc(customerId).stream().map(ContactResponse::from).toList();
    }

    @Transactional
    public ContactResponse addContact(Long customerId, ContactRequest r) {
        Customer c = find(customerId);
        Contact contact = new Contact(c, r.firstName().trim(), r.lastName().trim());
        contact.update(r.firstName().trim(), r.lastName().trim(), r.email(), r.phone(), r.jobTitle());
        c.getContacts().add(contact);
        return ContactResponse.from(contacts.save(contact));
    }

    @Transactional
    public ContactResponse updateContact(Long contactId, ContactRequest r) {
        Contact contact = contacts.findById(contactId)
                .orElseThrow(() -> new NotFoundException("Contact " + contactId + " introuvable"));
        contact.update(r.firstName().trim(), r.lastName().trim(), r.email(), r.phone(), r.jobTitle());
        return ContactResponse.from(contact);
    }

    @Transactional
    public void deleteContact(Long contactId) {
        Contact contact = contacts.findById(contactId)
                .orElseThrow(() -> new NotFoundException("Contact " + contactId + " introuvable"));
        contact.getCustomer().getContacts().remove(contact);
        contacts.delete(contact);
    }

    /** Motif LIKE insensible à la casse ; les jokers saisis par l'utilisateur sont neutralisés. */
    static String likePattern(String q) {
        if (q == null || q.isBlank()) {
            return "%";
        }
        String escaped = q.trim().toLowerCase(java.util.Locale.ROOT).replace("%", "").replace("_", "");
        return "%" + escaped + "%";
    }

    private Customer find(Long id) {
        return customers.findById(id).orElseThrow(() -> new NotFoundException("Client " + id + " introuvable"));
    }

    private static void apply(Customer c, CustomerRequest r) {
        c.update(r.name().trim(), r.industry(), r.website(), r.email(), r.phone(), r.address(), r.city(),
                r.country(), r.ownerId());
    }

    private static String subject(Customer c) {
        return "customer/" + c.getId();
    }

    /** Charge utile de created/updated : pas de données personnelles (ni e-mail ni téléphone). */
    public record CustomerChanged(Long customerId, String name, String industry, String city, Long ownerId,
                                  Instant occurredAt) {
        static CustomerChanged of(Customer c) {
            return new CustomerChanged(c.getId(), c.getName(), c.getIndustry(), c.getCity(), c.getOwnerId(),
                    Instant.now());
        }
    }

    public record CustomerDeleted(Long customerId, String reason, Long requestedBy, Instant occurredAt) { }
}
