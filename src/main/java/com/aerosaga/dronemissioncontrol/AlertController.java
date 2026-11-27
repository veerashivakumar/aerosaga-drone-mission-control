package com.aerosaga.dronemissioncontrol;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    @GetMapping
    public List<Map<String, Object>> getAlerts() {
        return alertService.getAllAlerts();
    }

    @GetMapping("/unread-count")
    public Map<String, Object> getUnreadCount() {
        return Map.of("unreadCount", alertService.getUnreadCount());
    }

    @PutMapping("/{id}/read")
    public Map<String, Object> markAsRead(@PathVariable String id) {
        boolean updated = alertService.markAsRead(id);
        if (!updated) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert not found: " + id);
        }
        return Map.of("id", id, "read", true);
    }

    @PutMapping("/read-all")
    public Map<String, Object> markAllAsRead() {
        int count = alertService.markAllAsRead();
        return Map.of("markedReadCount", count, "unreadCount", 0);
    }

    @DeleteMapping
    public Map<String, Object> clearAlerts() {
        alertService.clearAllAlerts();
        return Map.of("cleared", true);
    }
}
