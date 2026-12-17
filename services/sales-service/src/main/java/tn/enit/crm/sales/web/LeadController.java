package tn.enit.crm.sales.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.crm.sales.domain.LeadStatus;
import tn.enit.crm.sales.dto.SalesDtos.ConvertLeadRequest;
import tn.enit.crm.sales.dto.SalesDtos.LeadRequest;
import tn.enit.crm.sales.dto.SalesDtos.LeadResponse;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityResponse;
import tn.enit.crm.sales.security.CurrentUser;
import tn.enit.crm.sales.service.LeadService;

@RestController
@RequestMapping("/api/v1/leads")
@Tag(name = "Leads")
public class LeadController {

    private final LeadService leads;

    public LeadController(LeadService leads) {
        this.leads = leads;
    }

    @GetMapping
    public List<LeadResponse> list(@RequestParam(required = false) LeadStatus status) {
        return leads.list(status);
    }

    @GetMapping("/{id}")
    public LeadResponse get(@PathVariable Long id) {
        return leads.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Création : publie crm.sales.lead-created")
    public LeadResponse create(@Valid @RequestBody LeadRequest request) {
        return leads.create(request, CurrentUser.id());
    }

    @PostMapping("/{id}/convert")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Conversion en opportunité (client existant, vérifié via Dapr)")
    public OpportunityResponse convert(@PathVariable Long id, @Valid @RequestBody ConvertLeadRequest request) {
        return leads.convert(id, request);
    }

    @PostMapping("/{id}/disqualify")
    public LeadResponse disqualify(@PathVariable Long id) {
        return leads.disqualify(id);
    }
}
