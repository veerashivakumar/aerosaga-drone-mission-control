package com.aerosaga.dronemissioncontrol;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MissionStatusActivityImpl implements MissionStatusActivity {

    private static final Logger logger =
            LoggerFactory.getLogger(MissionStatusActivityImpl.class);

    private final MissionStateService missionStateService;

    public MissionStatusActivityImpl(MissionStateService missionStateService) {
        this.missionStateService = missionStateService;
    }

    @Override
    public void markInProgress(String missionId) {
        missionStateService.updateStatus(missionId, "IN_PROGRESS");
        logger.info("Mission {} is now IN_PROGRESS", missionId);
    }

    @Override
    public void markReturningToBase(String missionId) {
        missionStateService.updateStatus(missionId, "RETURNING_TO_BASE");
        logger.info("Mission {} is now RETURNING_TO_BASE", missionId);
    }

    @Override
    public void markCompleted(String missionId) {
        missionStateService.updateStatus(missionId, "COMPLETED");
        logger.info("Mission {} is now COMPLETED", missionId);
    }

    @Override
    public void markAborted(String missionId) {
        missionStateService.updateStatus(missionId, "ABORTED");
        logger.info("Mission {} was ABORTED", missionId);
    }

    @Override
    public void markCancelled(String missionId) {
        missionStateService.updateStatus(missionId, "CANCELLED");
        logger.info("Mission {} was CANCELLED", missionId);
    }

    @Override
    public void markPaused(String missionId) {
        missionStateService.updateStatus(missionId, "PAUSED");
        logger.info("Mission {} is waiting for drone reconnection", missionId);
    }

    @Override
    public void markFailed(String missionId, String failureCode) {
        missionStateService.markFailed(missionId, failureCode);
        logger.error("Mission {} failed with code {}", missionId, failureCode);
    }

    @Override
    public void markRecoveryOutcome(
            String missionId, String outcome, String details) {
        missionStateService.markRecoveryOutcome(
                missionId, outcome, details);
        logger.info("Mission {} recovery outcome: {} ({})",
                missionId, outcome, details);
    }

    @Override
    public void updateStep(String missionId, String step) {
        missionStateService.updateStep(missionId, step);
        logger.info("Mission {} step updated to {}", missionId, step);
    }

    @Override
    public void markPreFlight(String missionId) {
        missionStateService.updateStep(missionId, "PRE_FLIGHT");
        logger.info("Mission {} pre-flight checks passed", missionId);
    }

    @Override
    public void markTakeoff(String missionId) {
        missionStateService.updateStep(missionId, "TAKEOFF");
        logger.info("Mission {} drone takeoff initiated", missionId);
    }

    @Override
    public void markEnRoute(String missionId) {
        missionStateService.updateStep(missionId, "EN_ROUTE");
        logger.info("Mission {} drone en-route to destination", missionId);
    }

    @Override
    public void markArrived(String missionId) {
        missionStateService.updateStep(missionId, "ARRIVED");
        logger.info("Mission {} drone arrived at delivery destination", missionId);
    }

    @Override
    public void performPackageDelivery(String missionId) {
        missionStateService.updateStep(missionId, "PACKAGE_DELIVERY");
        logger.info("Mission {} package release mechanism activated", missionId);
    }

    @Override
    public void confirmDelivery(String missionId) {
        missionStateService.confirmDelivery(missionId, "CONFIRMED");
        logger.info("Mission {} delivery confirmed successfully", missionId);
    }
}
