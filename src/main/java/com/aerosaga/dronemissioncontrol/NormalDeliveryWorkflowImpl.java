package com.aerosaga.dronemissioncontrol;

import java.time.Duration;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.workflow.Workflow;

public class NormalDeliveryWorkflowImpl
        implements NormalDeliveryWorkflow {

    private static final String TERMINAL_COMMANDS_CHANGE_ID =
            "aerosaga-mission-terminal-commands-v1";
    private static final String RECONNECTION_CHANGE_ID =
            "aerosaga-drone-reconnection-v1";
    private static final String FAILURE_PERSISTENCE_CHANGE_ID =
            "aerosaga-persistent-workflow-failure-v1";
    private static final String SIMULATED_ARRIVAL_CHANGE_ID =
            "aerosaga-simulated-mission-arrival-v1";
    private static final long DEFAULT_RECONNECTION_TIMEOUT_SECONDS = 30;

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
    private boolean offlineRequested;
    private boolean reconnected;
    private boolean deliveryArrived;
    private boolean returnedToBase;
    private long reconnectionTimeoutSeconds =
            DEFAULT_RECONNECTION_TIMEOUT_SECONDS;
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
    public void requestOffline(long timeoutSeconds) {
        offlineRequested = true;
        if (timeoutSeconds > 0) {
            reconnectionTimeoutSeconds = timeoutSeconds;
        }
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
    public void deliverMission(String missionId) {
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
                deliverWithSimulation(
                        missionId, terminalCommandVersion,
                        retryableActivity);
            } else if (reconnectionVersion == Workflow.DEFAULT_VERSION) {
                deliverLegacyMission(
                        missionId, terminalCommandVersion, legacyActivity);
            } else {
                deliverWithRecovery(
                        missionId, terminalCommandVersion, retryableActivity);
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

    private void deliverWithSimulation(
            String missionId,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        activity.markPreFlight(missionId);
        activity.markTakeoff(missionId);
        workflowState = "IN_PROGRESS";
        activity.markInProgress(missionId);
        activity.markEnRoute(missionId);

        while (true) {
            Workflow.await(
                    () -> deliveryArrived || abortRequested
                            || cancelRequested || returnToBaseRequested
                            || offlineRequested);

            if (cancelRequested) {
                activity.markCancelled(missionId);
                workflowState = "CANCELLED";
                return;
            }
            if (abortRequested || returnToBaseRequested) {
                returnToBaseWithSimulation(
                        missionId, abortRequested,
                        terminalCommandVersion, activity);
                return;
            }
            if (offlineRequested) {
                offlineRequested = false;
                reconnected = false;
                activity.markPaused(missionId);
                workflowState = "WAITING_FOR_RECONNECTION";

                boolean recovered = Workflow.await(
                        Duration.ofSeconds(reconnectionTimeoutSeconds),
                        () -> reconnected || abortRequested
                                || cancelRequested || returnToBaseRequested);

                if (cancelRequested) {
                    activity.markCancelled(missionId);
                    workflowState = "CANCELLED";
                    return;
                }
                if (returnToBaseRequested || abortRequested) {
                    activity.markRecoveryOutcome(
                            missionId,
                            "NOT_ATTEMPTED",
                            "Operator requested return before reconnection");
                    returnToBaseWithSimulation(
                            missionId, abortRequested,
                            terminalCommandVersion, activity);
                    return;
                }
                if (!recovered || !reconnected) {
                    activity.markRecoveryOutcome(
                            missionId,
                            "FAILED",
                            "Drone reconnection timeout expired");
                    returnToBaseWithSimulation(
                            missionId, false,
                            terminalCommandVersion, activity);
                    return;
                }

                activity.markRecoveryOutcome(
                        missionId,
                        "SUCCEEDED",
                        "Drone reconnected successfully");
                activity.markInProgress(missionId);
                activity.markEnRoute(missionId);
                workflowState = "IN_PROGRESS";
                continue;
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
        }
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

    private void deliverLegacyMission(
            String missionId,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        Workflow.getLogger(NormalDeliveryWorkflowImpl.class)
                .info("Starting normal delivery for mission " + missionId);

        workflowState = "IN_PROGRESS";
        activity.markInProgress(missionId);

        boolean abortReceived;

        if (terminalCommandVersion == Workflow.DEFAULT_VERSION) {
            abortReceived = Workflow.await(
                    Duration.ofSeconds(10),
                    () -> abortRequested);
        } else {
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
                returnToBase(missionId, terminalCommandVersion, activity);
                return;
            }

            abortReceived = abortRequested;
        }

        if (abortReceived) {
            Workflow.getLogger(NormalDeliveryWorkflowImpl.class)
                    .info("Emergency abort received for mission "
                            + missionId);

            workflowState = "RETURNING_TO_BASE";
            activity.markReturningToBase(missionId);
            Workflow.sleep(Duration.ofSeconds(10));

            if (terminalCommandVersion != Workflow.DEFAULT_VERSION) {
                activity.markAborted(missionId);
                workflowState = "ABORTED";
                return;
            }
        }

        activity.markCompleted(missionId);
        workflowState = "COMPLETED";
        Workflow.getLogger(NormalDeliveryWorkflowImpl.class)
                .info("Mission " + missionId + " completed.");
    }

    private void deliverWithRecovery(
            String missionId,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        Workflow.getLogger(NormalDeliveryWorkflowImpl.class)
                .info("Starting normal delivery for mission " + missionId);

        workflowState = "IN_PROGRESS";
        activity.markInProgress(missionId);

        Workflow.await(
                Duration.ofSeconds(10),
                () -> abortRequested || cancelRequested
                        || returnToBaseRequested || offlineRequested);

        if (cancelRequested) {
            activity.markCancelled(missionId);
            workflowState = "CANCELLED";
            return;
        }

        if (abortRequested) {
            returnToBase(missionId, terminalCommandVersion, activity);
            return;
        }

        if (returnToBaseRequested) {
            returnToBase(missionId, terminalCommandVersion, activity);
            return;
        }

        if (offlineRequested) {
            activity.markPaused(missionId);
            workflowState = "WAITING_FOR_RECONNECTION";

            Workflow.await(
                    Duration.ofSeconds(reconnectionTimeoutSeconds),
                    () -> reconnected || abortRequested || cancelRequested
                            || returnToBaseRequested);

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
                returnToBase(missionId, terminalCommandVersion, activity);
                return;
            }

            if (!reconnected || abortRequested) {
                if (!reconnected) {
                    activity.markRecoveryOutcome(
                            missionId,
                            abortRequested
                                    ? "NOT_ATTEMPTED" : "FAILED",
                            abortRequested
                                    ? "Operator aborted before drone reconnection"
                                    : "Drone reconnection timeout expired");
                }
                returnToBase(missionId, terminalCommandVersion, activity);
                return;
            }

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
                returnToBase(missionId, terminalCommandVersion, activity);
                return;
            }

            if (abortRequested) {
                returnToBase(missionId, terminalCommandVersion, activity);
                return;
            }
        }

        activity.markCompleted(missionId);
        workflowState = "COMPLETED";
        Workflow.getLogger(NormalDeliveryWorkflowImpl.class)
                .info("Mission " + missionId + " completed.");
    }

    private void returnToBase(
            String missionId,
            int terminalCommandVersion,
            MissionStatusActivity activity) {
        workflowState = "RETURNING_TO_BASE";
        activity.markReturningToBase(missionId);
        Workflow.sleep(Duration.ofSeconds(10));

        if (abortRequested
                && terminalCommandVersion != Workflow.DEFAULT_VERSION) {
            activity.markAborted(missionId);
            workflowState = "ABORTED";
            return;
        }

        activity.markCompleted(missionId);
        workflowState = "COMPLETED";
    }
}
