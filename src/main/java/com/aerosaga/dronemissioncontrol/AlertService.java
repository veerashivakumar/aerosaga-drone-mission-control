package com.aerosaga.dronemissioncontrol;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertService {

    private static final Logger logger = LoggerFactory.getLogger(AlertService.class);

    private final AlertRepository alertRepository;
    private final WebSocketEventService webSocketEventService;

    public AlertService(
            AlertRepository alertRepository,
            WebSocketEventService webSocketEventService) {
        this.alertRepository = alertRepository;
        this.webSocketEventService = webSocketEventService;
    }

    @Transactional
    public Map<String, Object> createAlert(
            String type,
            String severity,
            String title,
            String detail,
            String droneId,
            String missionId) {

        // Prevent duplicate unread alerts of the same type for drone or mission
        if (droneId != null && alertRepository.existsByTypeAndDroneIdAndReadFalse(type, droneId)) {
            return null;
        }
        if (missionId != null && alertRepository.existsByTypeAndMissionIdAndReadFalse(type, missionId)) {
            return null;
        }

        String id = UUID.randomUUID().toString();
        AlertEntity entity = new AlertEntity(
                id, type, severity, title, detail, droneId, missionId);
        entity = alertRepository.save(entity);

        Map<String, Object> alertMap = toMap(entity);
        try {
            webSocketEventService.publishAlert(alertMap);
        } catch (Exception e) {
            logger.warn("Could not broadcast alert over WebSocket: {}", e.getMessage());
        }

        logger.info("Alert created: [{}] {} - {}", severity, title, detail);
        return alertMap;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllAlerts() {
        return alertRepository.findAllByOrderByTimestampDesc().stream()
                .map(this::toMap)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public long getUnreadCount() {
        return alertRepository.countByReadFalse();
    }

    @Transactional
    public boolean markAsRead(String id) {
        return alertRepository.findById(id).map(entity -> {
            entity.setRead(true);
            alertRepository.save(entity);
            return true;
        }).orElse(false);
    }

    @Transactional
    public int markAllAsRead() {
        List<AlertEntity> unread = alertRepository.findAll().stream()
                .filter(a -> !a.isRead())
                .peek(a -> a.setRead(true))
                .collect(Collectors.toList());
        alertRepository.saveAll(unread);
        return unread.size();
    }

    @Transactional
    public void clearAllAlerts() {
        alertRepository.deleteAll();
    }

    private Map<String, Object> toMap(AlertEntity entity) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", entity.getId());
        map.put("type", entity.getType());
        map.put("severity", entity.getSeverity());
        map.put("title", entity.getTitle());
        map.put("detail", entity.getDetail());
        map.put("droneId", entity.getDroneId());
        map.put("missionId", entity.getMissionId());
        map.put("read", entity.isRead());
        map.put("timestamp", entity.getTimestamp() != null ? entity.getTimestamp().toString() : Instant.now().toString());
        return map;
    }
}
