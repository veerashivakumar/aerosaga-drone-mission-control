
package com.aerosaga.dronemissioncontrol;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "drone_telemetry")
public class TelemetryEntity {

    @Id
    private String droneId;

    private double latitude;
    private double longitude;
    private double altitude;
    private double batteryPercent;

    private Double speedMetersPerSecond;
    private Double headingDegrees;
    private Double missionProgressPercent;
    private String missionId;
    private String currentWaypoint;
    private String flightState;
    private String telemetrySource;
    private String connectionStatus;

    @Column(nullable = false)
    private String timestamp;

    public TelemetryEntity() {
    }

    public TelemetryEntity(String droneId, double latitude,
            double longitude, double altitude,
            double batteryPercent, String timestamp) {
        this.droneId = droneId;
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitude = altitude;
        this.batteryPercent = batteryPercent;
        this.timestamp = timestamp;
    }

    public String getDroneId() {
        return droneId;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public double getAltitude() {
        return altitude;
    }

    public double getBatteryPercent() {
        return batteryPercent;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public Double getSpeedMetersPerSecond() {
        return speedMetersPerSecond;
    }

    public void setSpeedMetersPerSecond(Double speedMetersPerSecond) {
        this.speedMetersPerSecond = speedMetersPerSecond;
    }

    public Double getHeadingDegrees() {
        return headingDegrees;
    }

    public void setHeadingDegrees(Double headingDegrees) {
        this.headingDegrees = headingDegrees;
    }

    public Double getMissionProgressPercent() {
        return missionProgressPercent;
    }

    public void setMissionProgressPercent(Double missionProgressPercent) {
        this.missionProgressPercent = missionProgressPercent;
    }

    public String getMissionId() {
        return missionId;
    }

    public void setMissionId(String missionId) {
        this.missionId = missionId;
    }

    public String getCurrentWaypoint() {
        return currentWaypoint;
    }

    public void setCurrentWaypoint(String currentWaypoint) {
        this.currentWaypoint = currentWaypoint;
    }

    public String getFlightState() {
        return flightState;
    }

    public void setFlightState(String flightState) {
        this.flightState = flightState;
    }

    public String getTelemetrySource() {
        return telemetrySource;
    }

    public void setTelemetrySource(String telemetrySource) {
        this.telemetrySource = telemetrySource;
    }

    public String getConnectionStatus() {
        return connectionStatus;
    }

    public void setConnectionStatus(String connectionStatus) {
        this.connectionStatus = connectionStatus;
    }
}
