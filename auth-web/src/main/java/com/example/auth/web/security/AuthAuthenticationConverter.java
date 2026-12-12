package com.example.auth.web.security;

import java.util.List;
import java.util.Locale;

import com.example.auth.core.model.AuthPrincipal;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * JWT 声明转认证主体：cid 映射为 ROLE_CLIENT_&lt;cid&gt;。
 */
public class AuthAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final String CLAIM_CLIENT_ID = "cid";
    private static final String CLAIM_FAMILY_ID = "sid";
    private static final String CLAIM_VERSION = "ver";
    private static final String ROLE_PREFIX = "ROLE_CLIENT_";

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        String clientId = jwt.getClaimAsString(CLAIM_CLIENT_ID);
        String familyId = jwt.getClaimAsString(CLAIM_FAMILY_ID);
        Number version = jwt.getClaim(CLAIM_VERSION);
        AuthPrincipal principal = new AuthPrincipal(Long.valueOf(jwt.getSubject()), null, clientId, familyId,
                version == null ? null : version.longValue());
        String authority = ROLE_PREFIX + clientId.toUpperCase(Locale.ROOT);
        return new AuthAuthenticationToken(principal, jwt,
                List.of(new SimpleGrantedAuthority(authority)));
    }
}
