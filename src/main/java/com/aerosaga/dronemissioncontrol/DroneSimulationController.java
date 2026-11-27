package com.aerosaga.dronemissioncontrol;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/simulation")
public class DroneSimulationController {

    private final DroneSimulationService simulationService;

    public DroneSimulationController(
            DroneSimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @GetMapping("/status")
    public Map<String, Object> getStatus() {
        return simulationService.getStatus();
    }

    @PostMapping("/start")
    public Map<String, Object> start() {
        return simulationService.start();
    }

    @PostMapping("/stop")
    public Map<String, Object> stop() {
        return simulationService.stop();
    }

    @PostMapping("/environment")
    public Map<String, Object> setEnvironment(
            @org.springframework.web.bind.annotation.RequestParam
                    String mode) {
        try {
            return simulationService.setEnvironmentMode(mode);
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    e.getMessage());
        }
    }
}
