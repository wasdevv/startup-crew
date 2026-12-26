package dev.wasdevv.crew.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "dev.wasdevv.crew")
public class StartupCrewApplication {

    public static void main(String[] args) {
        SpringApplication.run(StartupCrewApplication.class, args);
    }
}
