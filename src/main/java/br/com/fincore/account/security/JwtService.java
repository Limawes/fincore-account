package br.com.fincore.account.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class JwtService {

    private final Algorithm algorithm;
    private final String issuer;
    private final String audience;

    public JwtService(@Value("${jwt.secret.key}") String secret,
                      @Value("${jwt.issuer}") String issuer,
                      @Value("${jwt.audience}") String audience) {
        this.algorithm = Algorithm.HMAC256(secret);
        this.issuer = issuer;
        this.audience = audience;
    }

    public AuthenticationResult validate(String token) {
        try {
            DecodedJWT jwt = JWT.require(algorithm)
                    .withIssuer(issuer)
                    .withAudience(audience)
                    .build()
                    .verify(token);
            if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
                return null;
            }
            String role = jwt.getClaim("role").asString();
            if ("SERVICE".equals(role)) {
                return new AuthenticationResult(null, "SERVICE");
            }
            if (!"USER".equals(role)) {
                return null;
            }
            return new AuthenticationResult(
                    UUID.fromString(jwt.getClaim("customerId").asString()), "USER");
        } catch (Exception exception) {
            return null;
        }
    }

    public record AuthenticationResult(UUID customerId, String role) {
    }
}
