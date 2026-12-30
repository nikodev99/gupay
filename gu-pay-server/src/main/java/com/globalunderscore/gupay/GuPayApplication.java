package com.globalunderscore.gupay;

import com.globalunderscore.gupay.config.GuPayProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(GuPayProperties.class)
public class GuPayApplication {
    static void main(String[] args) {
        SpringApplication.run(GuPayApplication.class, args);
    }
}