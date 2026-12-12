package com.example.auth.web;

import java.util.Locale;

import cloud.tianai.captcha.application.ImageCaptchaApplication;
import cloud.tianai.captcha.application.vo.ImageCaptchaVO;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import com.example.auth.core.audit.AuthAuditService;
import com.example.auth.core.audit.AuthEvent;
import com.example.auth.core.audit.AuthEventType;
import com.example.auth.core.audit.AuthResult;
import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.error.AuthErrorCode;
import com.example.auth.core.error.AuthException;
import com.example.auth.core.model.CaptchaAnswer;
import com.example.auth.core.ratelimit.AuthAttemptLimiter;
import com.example.auth.core.session.CaptchaTicketService;
import com.example.auth.core.spi.CaptchaVerifier;
import com.example.auth.web.dto.CaptchaVerifyRequest;
import com.example.auth.web.model.ApiResponse;
import com.example.auth.web.support.AuthRequestResolver;
import com.example.auth.web.vo.CaptchaTicketVO;
import com.example.auth.web.vo.CaptchaVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 滑块验证码端点。路径由 AuthEndpointRegistrar 动态注册。
 */
@RestController
@Tag(name = "滑块验证码", description = "生成滑块挑战、校验并签发一次性登录票据")
@RequiredArgsConstructor
public class CaptchaController {

    private static final long DEFAULT_CAPTCHA_EXPIRE_MILLIS = 120_000L;
    private static final long CAPTCHA_RATE_RETRY_SECONDS = 60L;

    private final ObjectProvider<ImageCaptchaApplication> captchaApplicationProvider;

    private final ObjectProvider<CaptchaVerifier> captchaVerifierProvider;

    private final CaptchaTicketService captchaTicketService;

    private final AuthAttemptLimiter limiter;

    private final AuthRequestResolver requestResolver;

    private final AuthAuditService auditService;

    private final AuthProperties properties;

    private final Environment environment;

    @Operation(summary = "生成滑块", description = "返回滑块背景图与滑块图")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "生成成功"))
    public ApiResponse<CaptchaVO> captcha(
            @Parameter(description = "验证码类型，默认 SLIDER") @RequestParam(value = "type", required = false)
            String type, HttpServletRequest request) {
        requestResolver.resolveClientId(request);
        if (!limiter.allowCaptchaGenerate(requestResolver.clientIp(request))) {
            throw AuthException.rateLimited(CAPTCHA_RATE_RETRY_SECONDS);
        }
        ImageCaptchaApplication application = captchaApplicationProvider.getIfAvailable();
        if (application == null) {
            throw AuthException.dependencyUnavailable();
        }
        String actualType = type == null || type.isBlank()
                ? CaptchaTypeConstant.SLIDER
                : type.trim().toUpperCase(Locale.ROOT);
        cloud.tianai.captcha.common.response.ApiResponse<ImageCaptchaVO> result =
                application.generateCaptcha(actualType);
        if (!result.isSuccess() || result.getData() == null) {
            throw AuthException.dependencyUnavailable();
        }
        ImageCaptchaVO vo = result.getData();
        int expiresIn = Math.toIntExact(environment.getProperty("captcha.expire.default", Long.class,
                DEFAULT_CAPTCHA_EXPIRE_MILLIS) / 1000);
        return ApiResponse.ok(new CaptchaVO(vo.getId(), vo.getType(), vo.getBackgroundImage(),
                vo.getTemplateImage(), vo.getBackgroundImageWidth(), vo.getBackgroundImageHeight(),
                vo.getTemplateImageWidth(), vo.getTemplateImageHeight(), expiresIn));
    }

    @Operation(summary = "校验滑块", description = "校验通过后签发票据，登录时一次性消费")
    @ApiResponses(@io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "校验成功"))
    public ApiResponse<CaptchaTicketVO> verify(@Valid @RequestBody CaptchaVerifyRequest body,
                                               HttpServletRequest request) {
        String clientId = requestResolver.resolveClientId(request);
        CaptchaVerifier verifier = captchaVerifierProvider.getIfAvailable();
        if (verifier == null) {
            throw AuthException.dependencyUnavailable();
        }
        try {
            verifier.verify(new CaptchaAnswer(body.id(), body.track()));
        } catch (AuthException ex) {
            if (ex.getErrorCode() == AuthErrorCode.CAPTCHA_INVALID) {
                auditService.publish(AuthEvent.builder()
                        .eventType(AuthEventType.CAPTCHA_FAIL)
                        .result(AuthResult.FAIL)
                        .reasonCode(AuthErrorCode.CAPTCHA_INVALID.name())
                        .clientId(clientId)
                        .ip(requestResolver.clientIp(request))
                        .userAgent(requestResolver.userAgent(request))
                        .build());
            }
            throw ex;
        }
        String ticket = captchaTicketService.issue(clientId);
        return ApiResponse.ok(new CaptchaTicketVO(ticket,
                Math.toIntExact(properties.getCaptcha().getTicketTtl().toSeconds())));
    }
}
