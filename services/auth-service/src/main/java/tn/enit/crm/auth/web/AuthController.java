package tn.enit.crm.auth.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tn.enit.crm.auth.dto.AuthDtos.LoginRequest;
import tn.enit.crm.auth.dto.AuthDtos.TokenResponse;
import tn.enit.crm.auth.dto.AuthDtos.UserResponse;
import tn.enit.crm.auth.security.JwtKeyProvider;
import tn.enit.crm.auth.service.AuthenticationService;
import tn.enit.crm.auth.service.UserService;

@RestController
@Tag(name = "Authentification")
public class AuthController {

    private final AuthenticationService authentication;
    private final UserService users;
    private final JwtKeyProvider keys;

    public AuthController(AuthenticationService authentication, UserService users, JwtKeyProvider keys) {
        this.authentication = authentication;
        this.users = users;
        this.keys = keys;
    }

    @PostMapping("/api/v1/auth/login")
    @Operation(summary = "Connexion : renvoie un JWT RS256")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authentication.login(request.email(), request.password());
    }

    @GetMapping("/api/v1/auth/me")
    @Operation(summary = "Profil de l'utilisateur connecté")
    public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return users.get(Long.valueOf(jwt.getSubject()));
    }

    /** JWKS : clé publique utilisée par Istio (RequestAuthentication) et les autres services. */
    @GetMapping("/.well-known/jwks.json")
    @Operation(summary = "Clés publiques de signature (JWKS)")
    public Map<String, Object> jwks() {
        return new com.nimbusds.jose.jwk.JWKSet(keys.rsaKey().toPublicJWK()).toJSONObject();
    }

    @ExceptionHandler(BadCredentialsException.class)
    ProblemDetail badCredentials(BadCredentialsException e) {
        return GlobalExceptionHandler.problem(HttpStatus.UNAUTHORIZED, "unauthorized", "Non authentifié", e.getMessage());
    }
}
