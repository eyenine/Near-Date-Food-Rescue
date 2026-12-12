package org.mcfb.rescueroute;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Nourish AI: near-date food rescue decision support. Reads static CSV exports; never writes to Primarius. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class RescueRouteApplication {
    public static void main(String[] args) {
        SpringApplication.run(RescueRouteApplication.class, args);
    }
}
