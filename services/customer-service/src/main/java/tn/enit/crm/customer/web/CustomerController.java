package tn.enit.crm.customer.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.crm.customer.dto.CustomerDtos.ContactRequest;
import tn.enit.crm.customer.dto.CustomerDtos.ContactResponse;
import tn.enit.crm.customer.dto.CustomerDtos.CustomerRequest;
import tn.enit.crm.customer.dto.CustomerDtos.CustomerResponse;
import tn.enit.crm.customer.dto.CustomerDtos.PageResponse;
import tn.enit.crm.customer.security.CurrentUser;
import tn.enit.crm.customer.service.CustomerService;
import tn.enit.crm.customer.service.CustomerService.DeletionReason;

@RestController
@RequestMapping("/api/v1/customers")
@Tag(name = "Clients")
public class CustomerController {

    private final CustomerService service;

    public CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Recherche paginée (q : nom, ville ou secteur)")
    public PageResponse<CustomerResponse> search(@RequestParam(required = false) String q,
                                                 @RequestParam(required = false) Long ownerId,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return service.search(q, ownerId, PageRequest.of(Math.max(page, 0), safeSize, Sort.by("name")));
    }

    @GetMapping("/{id}")
    public CustomerResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Création : publie crm.customer.created")
    public CustomerResponse create(@Valid @RequestBody CustomerRequest request) {
        return service.create(request, CurrentUser.id());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Modification : publie crm.customer.updated")
    public CustomerResponse update(@PathVariable Long id, @Valid @RequestBody CustomerRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('MANAGER','ADMIN')")
    @Operation(summary = "Suppression (MANAGER ou ADMIN) : publie crm.customer.deleted")
    public void delete(@PathVariable Long id) {
        service.delete(id, DeletionReason.DELETED, CurrentUser.id());
    }

    @DeleteMapping("/{id}/gdpr")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAnyRole('MANAGER','ADMIN')")
    @Operation(summary = "Droit à l'oubli (RGPD) : suppression ici et purge/anonymisation dans tous les services")
    public void gdprErase(@PathVariable Long id) {
        service.delete(id, DeletionReason.GDPR_ERASURE, CurrentUser.id());
    }

    @GetMapping("/{id}/contacts")
    public List<ContactResponse> contacts(@PathVariable Long id) {
        return service.listContacts(id);
    }

    @PostMapping("/{id}/contacts")
    @ResponseStatus(HttpStatus.CREATED)
    public ContactResponse addContact(@PathVariable Long id, @Valid @RequestBody ContactRequest request) {
        return service.addContact(id, request);
    }
}
