package com.quantforge;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point. Lives in the root package on purpose: component scanning starts here and
 * covers every module package below it (marketdata, alpaca, strategy, ...).
 *
 * <p>{@code @ConfigurationPropertiesScan} finds every {@code @ConfigurationProperties} record
 * in those packages, so each module declares its own settings without central registration.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class QuantforgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(QuantforgeApplication.class, args);
    }
}
