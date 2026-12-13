package com.cdms.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VietfulSimulatorApplication {

    static void main(String[] args) {
        SpringApplication.run(VietfulSimulatorApplication.class, args);
    }

}
