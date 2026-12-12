package com.codeasysolutions.pay;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PaymentsLabApplication {
    public static void main(String[] args) {
        SpringApplication.run(PaymentsLabApplication.class, args);
    }
}
