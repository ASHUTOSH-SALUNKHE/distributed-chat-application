package com.ashutosh.core_service.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration
@EnableJpaRepositories(basePackages = "com.ashutosh.core_service.repository.jpa")
public class JpaConfig {
}
