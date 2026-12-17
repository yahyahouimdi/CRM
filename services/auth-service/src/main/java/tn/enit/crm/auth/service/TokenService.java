package tn.enit.crm.auth.service;

import java.time.Instant;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import tn.enit.crm.auth.config.CrmProperties;
import tn.enit.crm.auth.domain.User;
import tn.enit.crm.auth.security.JwtKeyProvider;

/**
 * Émet les JWT signés RS256. Claims : {@code sub} (id utilisateur), {@code name},
 * {@code roles}. Pas d'e-mail dans le jeton (minimisation des données personnelles).
 */
@Service
public class TokenService {

    private final JwtEncoder encoder;
    private final JwtKeyProvider keys;
    private final CrmProperties.Jwt config;

    public TokenService(JwtEncoder encoder, JwtKeyProvider keys, CrmProperties props) {
        this.encoder = encoder;
        this.keys = keys;
        this.config = props.jwt();
    }

    public String issue(User user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(config.issuer())
                .audience(List.of(config.audience()))
                .subject(String.valueOf(user.getId()))
                .issuedAt(now)
                .expiresAt(now.plus(config.ttl()))
                .claim("name", user.getFullName())
                .claim("roles", List.of(user.getRole().name()))
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(keys.rsaKey().getKeyID()).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long ttlSeconds() {
        return config.ttl().toSeconds();
    }
}
