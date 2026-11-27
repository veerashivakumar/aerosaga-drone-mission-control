
package com.aerosaga.dronemissioncontrol;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

@Service
public class WebSocketEventService {

    private final SimpMessagingTemplate messagingTemplate;

    public WebSocketEventService(
            SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void publishTelemetry(Map<String, Object> telemetry) {

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("event", "TELEMETRY_UPDATE");
        message.put("data", telemetry);

        messagingTemplate.convertAndSend(
                "/topic/TELEMETRY_UPDATE",
                (Object) message
        );
    }

    public void publishMissionStatus(Map<String, ?> mission) {

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("event", "MISSION_STATUS_UPDATE");
        message.put("data", mission);

        messagingTemplate.convertAndSend(
                "/topic/MISSION_STATUS_UPDATE",
                (Object) message
        );
    }

    public void publishAlert(Map<String, Object> alert) {

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("event", "ALERT_UPDATE");
        message.put("data", alert);

        messagingTemplate.convertAndSend(
                "/topic/ALERTS",
                (Object) message
        );
    }
}
