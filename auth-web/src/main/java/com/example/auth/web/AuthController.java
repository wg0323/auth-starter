package com.example.auth.web;

import java.time.format.DateTimeFormatter;
import java.util.List;

import com.example.auth.core.config.ClientProperties;
import com.example.auth.core.config.TransportType;
import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.core.model.AuthTokens;
import com.example.auth.core.model.LoginRequestData;
import com.example.auth.core.model.LoginResult;
import com.example.auth.core.model.SessionView;
import com.example.auth.core.session.SessionService;
import com.example.auth.web.dto.LoginRequest;
import com.example.auth.web.dto.RefreshRequest;
import com.example.auth.web.model.ApiResponse;
import com.example.auth.web.support.AuthRequestResolver;
import com.example.auth.web.support.CookieWriter;
import com.example.auth.web.support.OriginGuard;
import com.example.auth.web.vo.LoginVO;
import com.example.auth.web.vo.SessionVO;
import com.example.auth.web.vo.TokenVO;
import com.example.auth.web.vo.UserVO;
import com.example.auth.web.security.AccessTokenDecoder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证端点。路径由 AuthEndpointRegistrar 按 clients[].path 动态注册。
 */
@RestController
@Tag(name = "认证", description = "登录、刷新、登出、会话管理")
@RequiredArgsConstructor
public class AuthController {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String TOKEN_TYPE = "Bearer";
    private static final String NO_STORE = "no-store";

    private final com.example.auth.core.session.AuthLoginService loginService;
    private final SessionService sessionService;

    private final AuthRequestResolver requestResolver;

    private final CookieWriter cookieWriter;

    private final OriginGuard originGuard;

    private final AccessTokenDecoder accessTokenDecoder;

    @Operation(summary = "登录", description = "按 grantType 分发登录方式")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "登录成功"))
    public ApiResponse<LoginVO> login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
                                      HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        String clientId = requestResolver.resolveClientId(request);
        ClientProperties client = requestResolver.requireClient(clientId);
        if (client.getTransport() == TransportType.BODY
                && (body.deviceId() == null || body.deviceId().isBlank())) {
            throw new AuthException(AuthErrorCode.PARAM_INVALID, "deviceId 不能为空");
        }
        LoginRequestData data = new LoginRequestData(body.grantType(), body.username(), body.password(),
                body.smsCode(), body.phoneCode(), body.code(), body.deviceId(), body.captchaTicket());
        LoginResult result = loginService.login(data, clientId, requestResolver.clientIp(request),
                requestResolver.userAgent(request));
        AuthTokens tokens = result.tokens();
        if (client.getTransport() == TransportType.COOKIE) {
            cookieWriter.write(response, clientId, client, tokens.refreshToken());
        }
        String refreshToken = client.getTransport() == TransportType.COOKIE ? null : tokens.refreshToken();
        return ApiResponse.ok(new LoginVO(tokens.accessToken(), TOKEN_TYPE, tokens.expiresIn(), refreshToken,
                new UserVO(result.userId(), result.clientId(), result.displayName())));
    }

    @Operation(summary = "刷新", description = "轮换 refresh token，cookie 模式从 Cookie 读取")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "刷新成功"))
    public ApiResponse<TokenVO> refresh(@Valid @RequestBody(required = false) RefreshRequest body,
                                        HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE);
        String clientId = requestResolver.resolveClientId(request);
        ClientProperties client = requestResolver.requireClient(clientId);
        String presented;
        String deviceId;
        if (client.getTransport() == TransportType.COOKIE) {
            originGuard.validate(request);
            presented = cookieWriter.read(request, clientId);
            deviceId = null;
        } else {
            if (body == null || body.refreshToken() == null || body.refreshToken().isBlank()) {
                throw AuthException.invalidRefresh();
            }
            presented = body.refreshToken();
            deviceId = body.deviceId();
            if (deviceId == null || deviceId.isBlank()) {
                throw new AuthException(com.example.auth.core.error.AuthErrorCode.PARAM_INVALID,
                        "deviceId 不能为空");
            }
        }
        AuthTokens tokens = sessionService.refresh(presented, clientId, deviceId,
                requestResolver.clientIp(request), requestResolver.userAgent(request));
        if (client.getTransport() == TransportType.COOKIE) {
            cookieWriter.write(response, clientId, client, tokens.refreshToken());
        }
        String refreshToken = client.getTransport() == TransportType.COOKIE ? null : tokens.refreshToken();
        return ApiResponse.ok(new TokenVO(tokens.accessToken(), refreshToken, TOKEN_TYPE, tokens.expiresIn()));
    }

    @Operation(summary = "登出", description = "撤销当前会话；access 过期时可仅凭 refresh 撤销")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "登出成功"))
    public ApiResponse<Void> logout(@Valid @RequestBody(required = false) RefreshRequest body,
                                    HttpServletRequest request, HttpServletResponse response) {
        String clientId = requestResolver.resolveClientId(request);
        ClientProperties client = requestResolver.requireClient(clientId);
        String refreshToken;
        if (client.getTransport() == TransportType.COOKIE) {
            originGuard.validate(request);
            refreshToken = cookieWriter.read(request, clientId);
        } else {
            refreshToken = body == null ? null : body.refreshToken();
        }
        String familyId = parseFamilyId(request, clientId);
        sessionService.logout(familyId, refreshToken, clientId, requestResolver.clientIp(request),
                requestResolver.userAgent(request));
        if (client.getTransport() == TransportType.COOKIE) {
            cookieWriter.clear(response, clientId, client);
        }
        return ApiResponse.ok(null);
    }

    @Operation(summary = "全端登出", description = "撤销该用户全部会话")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "登出成功"))
    public ApiResponse<Void> logoutAll(@Parameter(hidden = true) @CurrentUser AuthPrincipal principal,
                                       HttpServletRequest request) {
        sessionService.logoutAll(principal.userId(), principal.clientId(), requestResolver.clientIp(request),
                requestResolver.userAgent(request));
        return ApiResponse.ok(null);
    }

    @Operation(summary = "会话列表", description = "当前用户指定端的活跃会话")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "查询成功"))
    public ApiResponse<List<SessionVO>> sessions(@Parameter(hidden = true) @CurrentUser AuthPrincipal principal,
                                                 HttpServletRequest request) {
        String clientId = requestResolver.resolveClientId(request);
        List<SessionVO> sessions = sessionService.sessions(principal.userId(), clientId).stream()
                .map(this::toVO)
                .toList();
        return ApiResponse.ok(sessions);
    }

    @Operation(summary = "踢掉会话", description = "只能操作本人会话")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "踢出成功"))
    public ApiResponse<Void> kick(
            @Parameter(description = "会话族", required = true) @PathVariable("familyId") String familyId,
            @Parameter(hidden = true) @CurrentUser AuthPrincipal principal) {
        sessionService.kickSession(principal.userId(), familyId);
        return ApiResponse.ok(null);
    }

    private String parseFamilyId(HttpServletRequest request, String clientId) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return null;
        }
        try {
            Jwt jwt = accessTokenDecoder.decode(header.substring(BEARER_PREFIX.length()));
            if (!clientId.equals(jwt.getClaimAsString("cid"))) {
                return null;
            }
            return jwt.getClaimAsString("sid");
        } catch (JwtException ex) {
            return null;
        }
    }

    private SessionVO toVO(SessionView view) {
        String lastUsedAt = view.lastUsedAt() == null ? null
                : DateTimeFormatter.ISO_INSTANT.format(view.lastUsedAt());
        return new SessionVO(view.familyId(), view.deviceName(), view.ip(), lastUsedAt);
    }
}
