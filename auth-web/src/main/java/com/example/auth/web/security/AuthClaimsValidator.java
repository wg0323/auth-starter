package com.example.auth.web.security;

import java.util.ArrayList;
import java.util.List;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * 校验 typ、cid、aud、sid、ver、sub 的声明完整性。
 */
public class AuthClaimsValidator implements OAuth2TokenValidator<Jwt> {

    private static final String CLAIM_CLIENT_ID = "cid";
    private static final String CLAIM_FAMILY_ID = "sid";
    private static final String CLAIM_VERSION = "ver";
    private static final String CLAIM_TYPE = "typ";
    private static final String TOKEN_TYPE = "access";
    private static final String ERROR_CODE = "invalid_token";

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        List<OAuth2Error> errors = new ArrayList<>();
        if (!TOKEN_TYPE.equals(jwt.getClaimAsString(CLAIM_TYPE))) {
            errors.add(new OAuth2Error(ERROR_CODE, "token 类型不是 access", null));
        }
        String clientId = jwt.getClaimAsString(CLAIM_CLIENT_ID);
        if (clientId == null || clientId.isBlank()) {
            errors.add(new OAuth2Error(ERROR_CODE, "缺少 cid", null));
        } else if (jwt.getAudience() == null || !jwt.getAudience().contains(clientId)) {
            errors.add(new OAuth2Error(ERROR_CODE, "aud 与 cid 不一致", null));
        }
        String familyId = jwt.getClaimAsString(CLAIM_FAMILY_ID);
        if (familyId == null || familyId.isBlank()) {
            errors.add(new OAuth2Error(ERROR_CODE, "缺少 sid", null));
        }
        if (!(jwt.getClaim(CLAIM_VERSION) instanceof Number)) {
            errors.add(new OAuth2Error(ERROR_CODE, "缺少 ver", null));
        }
        try {
            Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException ex) {
            errors.add(new OAuth2Error(ERROR_CODE, "sub 非法", null));
        }
        return errors.isEmpty()
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(errors);
    }
}
