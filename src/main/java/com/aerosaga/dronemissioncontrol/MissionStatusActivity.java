package com.aerosaga.dronemissioncontrol;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface MissionStatusActivity {

    @ActivityMethod
    void markInProgress(String missionId);

    @ActivityMethod
    void markReturningToBase(String missionId);

    @ActivityMethod
    void markCompleted(String missionId);

    @ActivityMethod
    void markAborted(String missionId);

    @ActivityMethod
    void markCancelled(String missionId);

    @ActivityMethod
    void markPaused(String missionId);

    @ActivityMethod
    void markFailed(String missionId, String failureCode);

    @ActivityMethod
    void markRecoveryOutcome(
            String missionId, String outcome, String details);

    @ActivityMethod
    void updateStep(String missionId, String step);

    @ActivityMethod
    void markPreFlight(String missionId);

    @ActivityMethod
    void markTakeoff(String missionId);

    @ActivityMethod
    void markEnRoute(String missionId);

    @ActivityMethod
    void markArrived(String missionId);

    @ActivityMethod
    void performPackageDelivery(String missionId);

    @ActivityMethod
    void confirmDelivery(String missionId);
}
