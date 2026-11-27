
package com.aerosaga.dronemissioncontrol;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "missions")
public class MissionEntity {

    @Id
    @Column(nullable = false, updatable = false)
    private String missionId;

    @Column(nullable = false)
    private String droneId;

    @Column(nullable = false, length = 100)
    private String destination;

    @Column(nullable = false)
    private String status;

    private String workflowType;

    private String workflowId;

    private String currentStep;

    private String packageId;

    private String deliveryResult;

    private Instant deliveredAt;

    private String failureCode;

    private String recoveryOutcome;

    private String recoveryDetails;

    @Column(updatable = false)
    private Instant createdAt;

    public MissionEntity() {
    }

    public MissionEntity(String missionId, String droneId,
            String destination, String status) {
        this.missionId = missionId;
        this.droneId = droneId;
        this.destination = destination;
        this.status = status;
        this.createdAt = Instant.now();
    }

    public String getMissionId() {
        return missionId;
    }

    public void setMissionId(String missionId) {
        this.missionId = missionId;
    }

    public String getDroneId() {
        return droneId;
    }

    public void setDroneId(String droneId) {
        this.droneId = droneId;
    }

    public String getDestination() {
        return destination;
    }

    public void setDestination(String destination) {
        this.destination = destination;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getWorkflowType() {
        return workflowType;
    }

    public void setWorkflowType(String workflowType) {
        this.workflowType = workflowType;
    }

    public String getWorkflowId() {
        return workflowId;
    }

    public void setWorkflowId(String workflowId) {
        this.workflowId = workflowId;
    }

    public String getCurrentStep() {
        return currentStep;
    }

    public void setCurrentStep(String currentStep) {
        this.currentStep = currentStep;
    }

    public String getPackageId() {
        return packageId;
    }

    public void setPackageId(String packageId) {
        this.packageId = packageId;
    }

    public String getDeliveryResult() {
        return deliveryResult;
    }

    public void setDeliveryResult(String deliveryResult) {
        this.deliveryResult = deliveryResult;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public void setDeliveredAt(Instant deliveredAt) {
        this.deliveredAt = deliveredAt;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public void setFailureCode(String failureCode) {
        this.failureCode = failureCode;
    }

    public String getRecoveryOutcome() {
        return recoveryOutcome;
    }

    public void setRecoveryOutcome(String recoveryOutcome) {
        this.recoveryOutcome = recoveryOutcome;
    }

    public String getRecoveryDetails() {
        return recoveryDetails;
    }

    public void setRecoveryDetails(String recoveryDetails) {
        this.recoveryDetails = recoveryDetails;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
