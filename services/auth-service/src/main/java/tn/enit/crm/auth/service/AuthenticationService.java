package tn.enit.crm.auth.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.crm.auth.domain.User;
import tn.enit.crm.auth.dto.AuthDtos.TokenResponse;
import tn.enit.crm.auth.dto.AuthDtos.UserResponse;
import tn.enit.crm.auth.repository.UserRepository;

/** Authentification par e-mail + mot de passe, puis émission d'un JWT. */
@Service
public class AuthenticationService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final MeterRegistry metrics;

    public AuthenticationService(UserRepository users, PasswordEncoder passwordEncoder, TokenService tokens,
                                 MeterRegistry metrics) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.metrics = metrics;
    }

    @Transactional(readOnly = true)
    public TokenResponse login(String email, String password) {
        User user = users.findByEmailIgnoreCase(email.trim())
                .filter(User::isActive)
                .filter(u -> passwordEncoder.matches(password, u.getPasswordHash()))
                .orElse(null);
        if (user == null) {
            // Métrique utile à la supervision sécurité (détection de force brute)
            metrics.counter("crm_auth_logins_total", "result", "failure").increment();
            // Message volontairement vague : ne pas révéler si le compte existe
            throw new BadCredentialsException("Identifiants invalides");
        }
        metrics.counter("crm_auth_logins_total", "result", "success").increment();
        return new TokenResponse(tokens.issue(user), "Bearer", tokens.ttlSeconds(), UserResponse.from(user));
    }
}
