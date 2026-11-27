
package com.aerosaga.dronemissioncontrol;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class DroneMissionControlApplication {

    public static void main(String[] args) {
        SpringApplication.run(DroneMissionControlApplication.class, args);
    }
}
