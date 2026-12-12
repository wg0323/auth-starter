package com.example.auth.web;

import com.example.auth.core.config.AuthProperties;
import com.example.auth.core.config.ClientProperties;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 端点注册器的关闭开关与冲突提示。
 */
class AuthEndpointRegistrarTest {

    @Test
    void shouldReportFriendlyMessageWhenEndpointAlreadyMapped() {
        RequestMappingHandlerMapping handlerMapping = mock(RequestMappingHandlerMapping.class);
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        AuthController controller = mock(AuthController.class);
        when(applicationContext.getBean(AuthController.class)).thenReturn(controller);
        doThrow(new IllegalStateException("Ambiguous mapping"))
                .when(handlerMapping).registerMapping(any(), any(), any());

        AuthEndpointRegistrar registrar = new AuthEndpointRegistrar(handlerMapping, properties(), applicationContext);
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                registrar::afterSingletonsInstantiated);
        assertTrue(exception.getMessage().contains("/api/admin/auth/login"), exception.getMessage());
        assertTrue(exception.getMessage().contains("app.auth.endpoints.enabled=false"), exception.getMessage());
    }

    @Test
    void shouldNotRegisterEndpointsWhenDisabled() {
        RequestMappingHandlerMapping handlerMapping = mock(RequestMappingHandlerMapping.class);
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        AuthProperties properties = properties();
        properties.getEndpoints().setEnabled(false);

        AuthEndpointRegistrar registrar = new AuthEndpointRegistrar(handlerMapping, properties, applicationContext);
        registrar.afterSingletonsInstantiated();

        verifyNoInteractions(handlerMapping, applicationContext);
    }

    private AuthProperties properties() {
        AuthProperties properties = new AuthProperties();
        ClientProperties client = new ClientProperties();
        client.setPath("/api/admin/auth");
        properties.getClients().put("admin", client);
        return properties;
    }
}
