package com.example.auth.web.security;

import java.util.Collection;

import com.example.auth.core.model.AuthPrincipal;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * 认证上下文使用 AuthPrincipal 作为 principal，JWT 作为 credentials。
 */
public class AuthAuthenticationToken extends AbstractAuthenticationToken {

    private final AuthPrincipal principal;

    private final Jwt jwt;

    public AuthAuthenticationToken(AuthPrincipal principal, Jwt jwt,
                                   Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.principal = principal;
        this.jwt = jwt;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return jwt;
    }

    @Override
    public Object getPrincipal() {
        return principal;
    }

    @Override
    public String getName() {
        return String.valueOf(principal.userId());
    }
}
