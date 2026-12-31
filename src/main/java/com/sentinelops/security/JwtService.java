package com.sentinelops.security;

import com.sentinelops.organization.OrganizationRole;
import com.sentinelops.user.UserAccount;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
public class JwtService {
    private final JwtEncoder encoder;
    private final long accessTokenSeconds;

    public JwtService(JwtEncoder encoder, @Value("${sentinelops.auth.access-token-seconds:300}") long accessTokenSeconds) {
        this.encoder = encoder;
        this.accessTokenSeconds = accessTokenSeconds;
    }

    public String issue(UserAccount user, UUID organizationId, OrganizationRole role) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("sentinelops").issuedAt(now)
                .expiresAt(now.plusSeconds(accessTokenSeconds)).subject(user.getId().toString())
                .claim("org_id", organizationId.toString()).claim("role", role.name())
                .claim("name", user.getName()).claim("email", user.getEmail()).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    public long expiresInSeconds() { return accessTokenSeconds; }
}
