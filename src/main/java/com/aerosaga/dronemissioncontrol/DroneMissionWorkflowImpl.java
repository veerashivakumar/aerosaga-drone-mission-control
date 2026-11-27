package com.aerosaga.dronemissioncontrol;

import java.time.Duration;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.workflow.Workflow;

public class DroneMissionWorkflowImpl
        implements DroneMissionWorkflow {

    private static final String TERMINAL_COMMANDS_CHANGE_ID =
            "aerosaga-mission-terminal-commands-v1";
    private static final String RECONNECTION_CHANGE_ID =
            "aerosaga-drone-reconnection-v1";
    private static final String FAILURE_PERSISTENCE_CHANGE_ID =
            "aerosaga-persistent-workflow-failure-v1";
    private static final String SIMULATED_ARRIVAL_CHANGE_ID =
            "aerosaga-simulated-mission-arrival-v1";

    private final MissionStatusActivity legacyActivity =
            Workflow.newActivityStub(
                    MissionStatusActivity.class,
                    ActivityOptions.newBuilder()
                            .setStartToCloseTimeout(Duration.ofMinutes(1))
                            .build());
    private final MissionStatusActivity retryableActivity =
            Workflow.newActivityStub(
                    MissionStatusActivity.class,
                    ActivityOptions.newBuilder()
                            .setStartToCloseTimeout(Duration.ofMinutes(1))
                            .setRetryOptions(RetryOptions.newBuilder()
                                    .setMaximumAttempts(3)
                                    .build())
                            .build());

    private boolean abortRequested;
    private boolean cancelRequested;
    private boolean returnToBaseRequested;
    private boolean reconnected;
    private boolean deliveryArrived;
    private boolean returnedToBase;
    private String workflowState = "STARTED";

    @Override
    public void requestAbort() {
        abortRequested = true;
    }

    @Override
    public void requestCancel() {
        cancelRequested = true;
    }

    @Override
    public void requestReturnToBase() {
        returnToBaseRequested = true;
    }

    @Override
    public void requestReconnected() {
        reconnected = true;
    }

    @Override
    public void requestDeliveryArrived() {
        deliveryArrived = true;
    }

    @Override
    public void requestReturnedToBase() {
        returnedToBase = true;
    }

    @Override
    public String getWorkflowState() {
        return workflowState;
    }

    @Override
    public void handleDroneOffline(
            String missionId,
            String droneId,
            long waitSeconds) {
        int terminalCommandVersion = Workflow.getVersion(
                TERMINAL_COMMANDS_CHANGE_ID,
                Workflow.DEFAULT_VERSION,
                1);
        int reconnectionVersion = Workflow.getVersion(
                RECONNECTION_CHANGE_ID,
                Workflow.DEFAULT_VERSION,
                1);
        int failurePersistenceVersion = Workflow.getVersion(
                FAILURE_PERSISTENCE_CHANGE_ID,
                Workflow.DEFAULT_VERSION,
                1);
        int simulatedArrivalVersion = Workflow.getVersion(
                SIMULATED_ARRIVAL_CHANGE_ID,
                Workflow.DEFAULT_VERSION,
                1);

        try {
            if (simulatedArrivalVersion != Workflow.DEFAULT_VERSION) {
                handleOfflineWithSimulation(
                        missionId, droneId, waitSeconds,
                        terminalCommandVersion, retryableActivity);
            } else if (reconnectionVersion == Workflow.DEFAULT_VERSION) {
                handleLegacyOffline(
                        missionId, droneId, waitSeconds,
                        terminalCommandVersion, legacyActivity);
            } else {
                handleOfflineWithRecovery(
                        missionId, droneId, waitSeconds,
                        terminalCommandVersion, retryableActivity);
            }
        } catch (RuntimeException failure) {
            workflowState = "FAILED";
            if (failurePersistenceVersion != Workflow.DEFAULT_VERSION) {
                retryableActivity.markFailed(
                        missionId, "WORKFLOW_EXECUTION_FAILURE");
            }
            throw failure;
        }
    }

    private void handleOfflineWithSimulation(
            String missionId,
            String droneId,
            long waitSeconds,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        Workflow.getLogger(DroneMissionWorkflowImpl.class)
                .info("Drone " + droneId
                        + " is offline and awaiting simulated recovery.");
        workflowState = "WAITING_FOR_RECONNECTION";
        boolean recovered = Workflow.await(
                Duration.ofSeconds(waitSeconds),
                () -> reconnected || abortRequested
                        || cancelRequested || returnToBaseRequested);

        if (cancelRequested) {
            activity.markCancelled(missionId);
            workflowState = "CANCELLED";
            return;
        }
        if (returnToBaseRequested) {
            activity.markRecoveryOutcome(
                    missionId,
                    "NOT_ATTEMPTED",
                    "Operator requested return to base before reconnection");
            returnToBaseWithSimulation(
                    missionId, false, terminalCommandVersion, activity);
            return;
        }

        if (recovered && reconnected && !abortRequested) {
            activity.markRecoveryOutcome(
                    missionId,
                    "SUCCEEDED",
                    "Drone reconnected successfully");
            activity.markInProgress(missionId);
            workflowState = "IN_PROGRESS";
            Workflow.await(
                    () -> deliveryArrived || abortRequested
                            || cancelRequested || returnToBaseRequested);

            if (cancelRequested) {
                activity.markCancelled(missionId);
                workflowState = "CANCELLED";
                return;
            }
            if (deliveryArrived) {
                activity.markArrived(missionId);
                activity.performPackageDelivery(missionId);
                activity.confirmDelivery(missionId);
                returnToBaseWithSimulation(
                        missionId, false,
                        terminalCommandVersion, activity);
                return;
            }
            returnToBaseWithSimulation(
                    missionId, abortRequested,
                    terminalCommandVersion, activity);
            return;
        }

        activity.markRecoveryOutcome(
                missionId,
                abortRequested ? "NOT_ATTEMPTED" : "FAILED",
                abortRequested
                        ? "Operator aborted before drone reconnection"
                        : "Drone reconnection timeout expired");
        returnToBaseWithSimulation(
                missionId, abortRequested,
                terminalCommandVersion, activity);
    }

    private void returnToBaseWithSimulation(
            String missionId,
            boolean abortReceived,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        workflowState = "RETURNING_TO_BASE";
        activity.markReturningToBase(missionId);
        Workflow.await(() -> returnedToBase || cancelRequested);

        if (cancelRequested) {
            activity.markCancelled(missionId);
            workflowState = "CANCELLED";
        } else if (abortReceived
                && terminalCommandVersion != Workflow.DEFAULT_VERSION) {
            activity.markAborted(missionId);
            workflowState = "ABORTED";
        } else {
            activity.markCompleted(missionId);
            workflowState = "COMPLETED";
        }
    }

    private void handleLegacyOffline(
            String missionId,
            String droneId,
            long waitSeconds,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        Workflow.getLogger(DroneMissionWorkflowImpl.class)
                .info("Drone " + droneId
                        + " is offline due to a storm.");

        workflowState = "WAITING_FOR_STORM";
        boolean abortReceived;

        if (terminalCommandVersion == Workflow.DEFAULT_VERSION) {
            abortReceived = Workflow.await(
                    Duration.ofSeconds(waitSeconds),
                    () -> abortRequested);
        } else {
            Workflow.await(
                    Duration.ofSeconds(waitSeconds),
                    () -> abortRequested || cancelRequested
                            || returnToBaseRequested);

            if (cancelRequested) {
                activity.markCancelled(missionId);
                workflowState = "CANCELLED";
                return;
            }

            abortReceived = abortRequested;
        }

        if (returnToBaseRequested) {
            activity.markRecoveryOutcome(
                    missionId,
                    "NOT_ATTEMPTED",
                    "Operator requested return to base before recovery");
            returnToBase(missionId, droneId, false,
                    terminalCommandVersion, activity);
            return;
        }

        if (abortReceived) {
            Workflow.getLogger(DroneMissionWorkflowImpl.class)
                    .info("Emergency abort received for mission "
                            + missionId);
        }

        returnToBase(missionId, droneId, abortReceived,
                terminalCommandVersion, activity);
    }

    private void handleOfflineWithRecovery(
            String missionId,
            String droneId,
            long waitSeconds,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        Workflow.getLogger(DroneMissionWorkflowImpl.class)
                .info("Drone " + droneId
                        + " is offline and awaiting reconnection.");

        workflowState = "WAITING_FOR_RECONNECTION";
        Workflow.await(
                Duration.ofSeconds(waitSeconds),
                () -> reconnected || abortRequested
                        || cancelRequested || returnToBaseRequested);

        if (cancelRequested) {
            activity.markCancelled(missionId);
            workflowState = "CANCELLED";
            return;
        }

        if (returnToBaseRequested) {
            activity.markRecoveryOutcome(
                    missionId,
                    "NOT_ATTEMPTED",
                    "Operator requested return to base before reconnection");
            returnToBase(missionId, droneId, false,
                    terminalCommandVersion, activity);
            return;
        }

        if (reconnected && !abortRequested) {
            activity.markRecoveryOutcome(
                    missionId,
                    "SUCCEEDED",
                    "Drone reconnected successfully");
            activity.markInProgress(missionId);
            workflowState = "IN_PROGRESS";
            Workflow.await(
                    Duration.ofSeconds(10),
                    () -> abortRequested || cancelRequested
                            || returnToBaseRequested);

            if (cancelRequested) {
                activity.markCancelled(missionId);
                workflowState = "CANCELLED";
                return;
            }

            if (returnToBaseRequested) {
                returnToBase(missionId, droneId, false,
                        terminalCommandVersion, activity);
                return;
            }

            if (abortRequested) {
                returnToBase(missionId, droneId, true,
                        terminalCommandVersion, activity);
                return;
            }

            activity.markCompleted(missionId);
            workflowState = "COMPLETED";
            Workflow.getLogger(DroneMissionWorkflowImpl.class)
                    .info("Mission " + missionId
                            + " completed after drone reconnection.");
            return;
        }

        if (abortRequested) {
            activity.markRecoveryOutcome(
                    missionId,
                    "NOT_ATTEMPTED",
                    "Operator aborted before drone reconnection");
        } else {
            activity.markRecoveryOutcome(
                    missionId,
                    "FAILED",
                    "Drone reconnection timeout expired");
        }
        returnToBase(missionId, droneId, abortRequested,
                terminalCommandVersion, activity);
    }

    private void returnToBase(
            String missionId,
            String droneId,
            boolean abortReceived,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        workflowState = "RETURNING_TO_BASE";
        activity.markReturningToBase(missionId);
        Workflow.getLogger(DroneMissionWorkflowImpl.class)
                .info("Drone " + droneId + " is returning to base.");

        Workflow.sleep(Duration.ofSeconds(10));

        if (abortReceived
                && terminalCommandVersion != Workflow.DEFAULT_VERSION) {
            activity.markAborted(missionId);
            workflowState = "ABORTED";
            return;
        }

        activity.markCompleted(missionId);
        workflowState = "COMPLETED";
        Workflow.getLogger(DroneMissionWorkflowImpl.class)
                .info("Mission " + missionId + " is now COMPLETED.");
    }
}
