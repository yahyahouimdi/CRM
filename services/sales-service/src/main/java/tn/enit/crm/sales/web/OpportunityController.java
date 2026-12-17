package tn.enit.crm.sales.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.crm.sales.domain.Stage;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityRequest;
import tn.enit.crm.sales.dto.SalesDtos.OpportunityResponse;
import tn.enit.crm.sales.dto.SalesDtos.StageChangeRequest;
import tn.enit.crm.sales.dto.SalesDtos.UpdateOpportunityRequest;
import tn.enit.crm.sales.security.CurrentUser;
import tn.enit.crm.sales.service.OpportunityService;

@RestController
@RequestMapping("/api/v1/opportunities")
@Tag(name = "Opportunités")
public class OpportunityController {

    private final OpportunityService opportunities;

    public OpportunityController(OpportunityService opportunities) {
        this.opportunities = opportunities;
    }

    @GetMapping
    @Operation(summary = "Liste filtrable par étape, commercial ou client")
    public List<OpportunityResponse> search(@RequestParam(required = false) Stage stage,
                                            @RequestParam(required = false) Long ownerId,
                                            @RequestParam(required = false) Long customerId) {
        return opportunities.search(stage, ownerId, customerId);
    }

    @GetMapping("/{id}")
    public OpportunityResponse get(@PathVariable Long id) {
        return opportunities.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Création (vérifie le client via Dapr service invocation)")
    public OpportunityResponse create(@Valid @RequestBody OpportunityRequest request) {
        return opportunities.create(request, CurrentUser.id(), null);
    }

    @PutMapping("/{id}")
    public OpportunityResponse update(@PathVariable Long id, @Valid @RequestBody UpdateOpportunityRequest request) {
        return opportunities.update(id, request);
    }

    @PatchMapping("/{id}/stage")
    @Operation(summary = "Changement d'étape : publie stage-changed, et won/lost à la clôture")
    public OpportunityResponse changeStage(@PathVariable Long id, @Valid @RequestBody StageChangeRequest request) {
        return opportunities.changeStage(id, request);
    }
}
