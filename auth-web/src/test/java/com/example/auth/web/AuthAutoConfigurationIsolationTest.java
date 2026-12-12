package com.example.auth.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class AuthAutoConfigurationIsolationTest {

    @Test
    void should_back_off_without_auth_properties() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AuthAutoConfiguration.class))
                .run(context -> assertThat(context).doesNotHaveBean(AuthController.class));
    }
}
