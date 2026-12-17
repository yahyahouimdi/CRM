package tn.enit.crm.auth.web;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.crm.auth.dto.AuthDtos.UserResponse;
import tn.enit.crm.auth.service.UserService;

/**
 * API interne appelée par Dapr service invocation (ex. notification-service qui cherche
 * l'e-mail du destinataire). Non routée par la gateway ; en Kubernetes, une
 * AuthorizationPolicy Istio n'autorise que les identités mTLS des services concernés.
 */
@Hidden
@RestController
public class InternalUserController {

    private final UserService users;

    public InternalUserController(UserService users) {
        this.users = users;
    }

    @GetMapping("/internal/v1/users/{id}")
    public UserResponse get(@PathVariable Long id) {
        return users.get(id);
    }
}
