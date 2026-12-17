package tn.enit.crm.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.util.ReflectionTestUtils;
import tn.enit.crm.auth.config.CrmProperties;
import tn.enit.crm.auth.domain.Role;
import tn.enit.crm.auth.domain.User;
import tn.enit.crm.auth.repository.UserRepository;
import tn.enit.crm.auth.security.JwtKeyProvider;
import tn.enit.crm.auth.security.SecurityConfig;

/** Test sans Spring : vraie signature RS256 et vraie vérification avec la clé publique. */
class AuthenticationServiceTest {

    UserRepository users = Mockito.mock(UserRepository.class);
    BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    JwtKeyProvider keys;
    AuthenticationService service;

    @BeforeEach
    void setUp() {
        var props = new CrmProperties(new CrmProperties.Jwt("crm-auth", "crm", Duration.ofMinutes(5), ""),
                null, null, null);
        keys = new JwtKeyProvider(props);
        var encoderJwt = new SecurityConfig().jwtEncoder(keys);
        service = new AuthenticationService(users, encoder, new TokenService(encoderJwt, keys, props), metrics);
    }

    @Test
    void loginIssuesVerifiableJwtWithRoles() {
        User u = new User("manager@crm.local", "Mariem", encoder.encode("secret123"), Role.MANAGER);
        ReflectionTestUtils.setField(u, "id", 2L);
        when(users.findByEmailIgnoreCase("manager@crm.local")).thenReturn(Optional.of(u));

        var response = service.login("manager@crm.local", "secret123");

        var jwt = NimbusJwtDecoder.withPublicKey(keys.publicKey()).build().decode(response.accessToken());
        assertThat(jwt.getSubject()).isEqualTo("2");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("MANAGER");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("crm-auth");
        assertThat(response.expiresIn()).isEqualTo(300);
        assertThat(metrics.counter("crm_auth_logins_total", "result", "success").count()).isEqualTo(1);
    }

    @Test
    void loginRejectsWrongPasswordAndInactiveUser() {
        User u = new User("c@crm.local", "C", encoder.encode("bon-mdp"), Role.COMMERCIAL);
        when(users.findByEmailIgnoreCase("c@crm.local")).thenReturn(Optional.of(u));

        assertThatThrownBy(() -> service.login("c@crm.local", "mauvais")).isInstanceOf(BadCredentialsException.class);
        u.setActive(false);
        assertThatThrownBy(() -> service.login("c@crm.local", "bon-mdp")).isInstanceOf(BadCredentialsException.class);
        assertThat(metrics.counter("crm_auth_logins_total", "result", "failure").count()).isEqualTo(2);
    }
}
