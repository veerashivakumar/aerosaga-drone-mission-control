package com.aerosaga.dronemissioncontrol;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;

class WebSocketEventServiceTests {

    @Test
    void publishesTelemetryUpdateToCorrectTopic() {
        SimpMessagingTemplate template =
                mock(SimpMessagingTemplate.class);

        WebSocketEventService service =
                new WebSocketEventService(template);

        Map<String, Object> telemetry = Map.of(
                "droneId", "DRONE-001",
                "batteryPercent", 78.0
        );

        service.publishTelemetry(telemetry);

        verify(template).convertAndSend(
                eq("/topic/TELEMETRY_UPDATE"),
                any(Object.class)
        );
    }

    @Test
    void publishesMissionStatusUpdateToCorrectTopic() {
        SimpMessagingTemplate template =
                mock(SimpMessagingTemplate.class);

        WebSocketEventService service =
                new WebSocketEventService(template);

        Map<String, String> mission = Map.of(
                "missionId", "test-mission",
                "status", "COMPLETED"
        );

        service.publishMissionStatus(mission);

        verify(template).convertAndSend(
                eq("/topic/MISSION_STATUS_UPDATE"),
                any(Object.class)
        );
    }
}
