package com.cloudtea;

import com.cloudtea.assistant.config.AiProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@EnableConfigurationProperties(AiProperties.class)
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class CloudTeaApplication {
    public static void main(String[] args) {
        SpringApplication.run(CloudTeaApplication.class, args);
    }
}
