package com.example.auth.testapp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

/**
 * 测试启动时建表。
 */
@Component
public class TestSchemaInitializer implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    public TestSchemaInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        jdbcTemplate.execute("DROP TABLE IF EXISTS auth_refresh_token");
        jdbcTemplate.execute("DROP TABLE IF EXISTS auth_user_state");
        jdbcTemplate.execute("DROP TABLE IF EXISTS auth_audit_log");
        ResourceDatabasePopulator populator =
                new ResourceDatabasePopulator(new ClassPathResource("auth-schema.sql"));
        populator.execute(jdbcTemplate.getDataSource());
    }
}
