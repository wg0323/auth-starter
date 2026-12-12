package com.example.auth.web;

import java.lang.reflect.Method;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.model.AuthPrincipal;
import com.example.auth.web.dto.CaptchaVerifyRequest;
import com.example.auth.web.dto.LoginRequest;
import com.example.auth.web.dto.RefreshRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 按 clients[].path 动态注册认证端点，路径完全由配置决定。
 */
@Slf4j
@RequiredArgsConstructor
public class AuthEndpointRegistrar implements SmartInitializingSingleton {

    private static final String CAPTCHA_CONTROLLER_BEAN = "authCaptchaController";

    private final RequestMappingHandlerMapping handlerMapping;

    private final AuthProperties properties;

    private final ApplicationContext applicationContext;

    @Override
    public void afterSingletonsInstantiated() {
        if (!properties.getEndpoints().isEnabled()) {
            if (properties.getCaptcha().isEnabled()) {
                log.warn("认证端点自动注册已关闭，但 captcha.enabled=true；业务必须自行提供各 client 的 /captcha 与 "
                                + "/captcha/verify，否则连续失败 {} 次后登录会持续返回 40112",
                        properties.getCaptcha().getRequiredAfterFailures());
            }
            log.info("认证端点自动注册已关闭（app.auth.endpoints.enabled=false）");
            return;
        }
        AuthController controller = applicationContext.getBean(AuthController.class);
        for (String clientId : properties.getClients().keySet()) {
            String basePath = properties.getClients().get(clientId).getPath();
            register(basePath, RequestMethod.POST, "login", "login", controller,
                    new Class<?>[]{LoginRequest.class, HttpServletRequest.class, HttpServletResponse.class});
            register(basePath, RequestMethod.POST, "refresh", "refresh", controller,
                    new Class<?>[]{RefreshRequest.class, HttpServletRequest.class, HttpServletResponse.class});
            register(basePath, RequestMethod.POST, "logout", "logout", controller,
                    new Class<?>[]{RefreshRequest.class, HttpServletRequest.class, HttpServletResponse.class});
            register(basePath, RequestMethod.POST, "logout-all", "logoutAll", controller,
                    new Class<?>[]{AuthPrincipal.class, HttpServletRequest.class});
            register(basePath, RequestMethod.GET, "sessions", "sessions", controller,
                    new Class<?>[]{AuthPrincipal.class, HttpServletRequest.class});
            register(basePath, RequestMethod.DELETE, "sessions/{familyId}", "kick", controller,
                    new Class<?>[]{String.class, AuthPrincipal.class});
        }
        if (properties.getCaptcha().isEnabled() && applicationContext.containsBean(CAPTCHA_CONTROLLER_BEAN)) {
            Object captchaController = applicationContext.getBean(CAPTCHA_CONTROLLER_BEAN);
            for (String clientId : properties.getClients().keySet()) {
                registerCaptcha(properties.getClients().get(clientId).getPath(), captchaController);
            }
        }
    }

    private void register(String basePath, RequestMethod method, String pathSuffix, String methodName,
                          Object handler, Class<?>[] parameterTypes) {
        String path = basePath + "/" + pathSuffix;
        try {
            Method targetMethod = handler.getClass().getMethod(methodName, parameterTypes);
            RequestMappingInfo info = RequestMappingInfo.paths(path).methods(method).build();
            doRegister(info, handler, targetMethod, method.name(), path);
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("认证端点方法缺失：" + methodName, ex);
        }
    }

    private void registerCaptcha(String basePath, Object handler) {
        try {
            Method captcha = handler.getClass().getMethod("captcha", String.class, HttpServletRequest.class);
            String captchaPath = basePath + "/captcha";
            doRegister(RequestMappingInfo.paths(captchaPath).methods(RequestMethod.GET).build(),
                    handler, captcha, RequestMethod.GET.name(), captchaPath);
            Method verify = handler.getClass().getMethod("verify", CaptchaVerifyRequest.class,
                    HttpServletRequest.class);
            String verifyPath = basePath + "/captcha/verify";
            doRegister(RequestMappingInfo.paths(verifyPath).methods(RequestMethod.POST).build(),
                    handler, verify, RequestMethod.POST.name(), verifyPath);
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("验证码端点方法缺失", ex);
        }
    }

    private void doRegister(RequestMappingInfo info, Object handler, Method method, String httpMethod,
                            String path) {
        try {
            handlerMapping.registerMapping(info, handler, method);
            log.debug("注册认证端点 {} {}", httpMethod, path);
        } catch (IllegalStateException ex) {
            throw new IllegalStateException("认证端点 " + httpMethod + " " + path
                    + " 已被业务映射占用；请删除旧映射，或设置 app.auth.endpoints.enabled=false 后自行实现认证端点", ex);
        }
    }
}
