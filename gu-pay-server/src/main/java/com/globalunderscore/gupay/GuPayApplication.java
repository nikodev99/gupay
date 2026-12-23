package com.globalunderscore.gupay;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties()
public class GuPayApplication {
    static void main(String[] args) {
        SpringApplication.run(GuPayApplication.class, args);
    }
}