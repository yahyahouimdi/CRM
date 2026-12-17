package tn.enit.crm.auth.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.crm.auth.domain.Role;
import tn.enit.crm.auth.dto.AuthDtos.CreateUserRequest;
import tn.enit.crm.auth.dto.AuthDtos.UserResponse;
import tn.enit.crm.auth.service.UserService;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Utilisateurs")
public class UserController {

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @GetMapping
    @Operation(summary = "Liste des utilisateurs")
    public List<UserResponse> list() {
        return users.list();
    }

    @GetMapping("/{id}")
    public UserResponse get(@PathVariable Long id) {
        return users.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Création d'un compte (ADMIN) : publie crm.auth.user-created")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return users.create(request);
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Active ou désactive un compte (ADMIN)")
    public UserResponse setActive(@PathVariable Long id, @RequestParam boolean value) {
        return users.setActive(id, value);
    }

    /** Variante filtrée par rôle, utile au frontend (liste des commerciaux). */
    @GetMapping(params = "role")
    public List<UserResponse> listByRole(@RequestParam Role role) {
        return users.listByRole(role);
    }
}
