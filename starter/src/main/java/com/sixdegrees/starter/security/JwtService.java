package com.sixdegrees.starter.security;

import com.sixdegrees.starter.config.JwtProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class JwtService {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;

    public IssuedToken issue(UserDetails userDetails) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plus(properties.getExpiration());

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.getIssuer())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(userDetails.getUsername())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        Jwt jwt = jwtEncoder.encode(JwtEncoderParameters.from(header, claims));

        return new IssuedToken(
                jwt.getTokenValue(),
                properties.getExpiration().getSeconds(),
                expiresAt
        );
    }

    public static class IssuedToken {

        private final String value;
        private final long expiresInSeconds;
        private final Instant expiresAt;

        public IssuedToken(String value, long expiresInSeconds, Instant expiresAt) {
            this.value = value;
            this.expiresInSeconds = expiresInSeconds;
            this.expiresAt = expiresAt;
        }

        public String getValue() {
            return value;
        }

        public long getExpiresInSeconds() {
            return expiresInSeconds;
        }

        public Instant getExpiresAt() {
            return expiresAt;
        }
    }
}
