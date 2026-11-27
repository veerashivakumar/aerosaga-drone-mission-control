package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.temporal.activity.ActivityOptions;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.common.WorkflowExecutionHistory;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.testing.WorkflowReplayer;
import io.temporal.worker.Worker;
import io.temporal.workflow.Workflow;

class MissionWorkflowReplayTests {

    private static final String TASK_QUEUE = "MISSION_REPLAY_TESTS";
    private static final String TERMINAL_COMMANDS_CHANGE_ID =
            "aerosaga-mission-terminal-commands-v1";

    private static final class RecordingActivity
            implements MissionStatusActivity {

        @Override
        public void markInProgress(String missionId) {
        }

        @Override
        public void markReturningToBase(String missionId) {
        }

        @Override
        public void markCompleted(String missionId) {
        }

        @Override
        public void markAborted(String missionId) {
        }

        @Override
        public void markCancelled(String missionId) {
        }

        @Override
        public void markPaused(String missionId) {
        }

        @Override
        public void markFailed(String missionId, String failureCode) {
        }

        @Override
        public void markRecoveryOutcome(
                String missionId, String outcome, String details) {
        }

        @Override
        public void updateStep(String missionId, String step) {
        }

        @Override
        public void markPreFlight(String missionId) {
        }

        @Override
        public void markTakeoff(String missionId) {
        }

        @Override
        public void markEnRoute(String missionId) {
        }

        @Override
        public void markArrived(String missionId) {
        }

        @Override
        public void performPackageDelivery(String missionId) {
        }

        @Override
        public void confirmDelivery(String missionId) {
        }
    }

    public static final class LegacyNormalDeliveryWorkflow
            implements NormalDeliveryWorkflow {

        public LegacyNormalDeliveryWorkflow() {
        }

        private final MissionStatusActivity activity =
                Workflow.newActivityStub(
                        MissionStatusActivity.class,
                        ActivityOptions.newBuilder()
                                .setStartToCloseTimeout(Duration.ofMinutes(1))
                                .build());
        private boolean abortRequested;
        private boolean cancelRequested;

        @Override
        public void requestAbort() {
            abortRequested = true;
        }

        @Override
        public void requestCancel() {
            cancelRequested = true;
        }

        @Override
        public void requestOffline(long timeoutSeconds) {
        }

        @Override
        public void requestReconnected() {
        }

        @Override
        public String getWorkflowState() {
            return "IN_PROGRESS";
        }

        @Override
        public void deliverMission(String missionId) {
            int terminalCommandVersion = Workflow.getVersion(
                    TERMINAL_COMMANDS_CHANGE_ID,
                    Workflow.DEFAULT_VERSION,
                    1);
            activity.markInProgress(missionId);

            boolean abortReceived;
            if (terminalCommandVersion == Workflow.DEFAULT_VERSION) {
                abortReceived = Workflow.await(
                        Duration.ofSeconds(10), () -> abortRequested);
            } else {
                Workflow.await(
                        Duration.ofSeconds(10),
                        () -> abortRequested || cancelRequested);
                if (cancelRequested) {
                    activity.markCancelled(missionId);
                    return;
                }
                abortReceived = abortRequested;
            }

            if (abortReceived) {
                activity.markReturningToBase(missionId);
                Workflow.sleep(Duration.ofSeconds(10));
                if (terminalCommandVersion != Workflow.DEFAULT_VERSION) {
                    activity.markAborted(missionId);
                    return;
                }
            }

            activity.markCompleted(missionId);
        }
    }

    public static final class LegacyDroneMissionWorkflow
            implements DroneMissionWorkflow {

        public LegacyDroneMissionWorkflow() {
        }

        private final MissionStatusActivity activity =
                Workflow.newActivityStub(
                        MissionStatusActivity.class,
                        ActivityOptions.newBuilder()
                                .setStartToCloseTimeout(Duration.ofMinutes(1))
                                .build());
        private boolean abortRequested;
        private boolean cancelRequested;

        @Override
        public void requestAbort() {
            abortRequested = true;
        }

        @Override
        public void requestCancel() {
            cancelRequested = true;
        }

        @Override
        public void requestReconnected() {
        }

        @Override
        public String getWorkflowState() {
            return "WAITING_FOR_STORM";
        }

        @Override
        public void handleDroneOffline(
                String missionId, String droneId, long waitSeconds) {
            int terminalCommandVersion = Workflow.getVersion(
                    TERMINAL_COMMANDS_CHANGE_ID,
                    Workflow.DEFAULT_VERSION,
                    1);

            boolean abortReceived;
            if (terminalCommandVersion == Workflow.DEFAULT_VERSION) {
                abortReceived = Workflow.await(
                        Duration.ofSeconds(waitSeconds),
                        () -> abortRequested);
            } else {
                Workflow.await(
                        Duration.ofSeconds(waitSeconds),
                        () -> abortRequested || cancelRequested);
                if (cancelRequested) {
                    activity.markCancelled(missionId);
                    return;
                }
                abortReceived = abortRequested;
            }

            activity.markReturningToBase(missionId);
            Workflow.sleep(Duration.ofSeconds(10));
            if (abortReceived
                    && terminalCommandVersion != Workflow.DEFAULT_VERSION) {
                activity.markAborted(missionId);
                return;
            }
            activity.markCompleted(missionId);
        }
    }

    @Test
    void replaysHistoryFromBeforeReconnectionWorkflowChanges()
            throws Exception {
        WorkflowExecutionHistory history;
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    LegacyNormalDeliveryWorkflow.class);
            worker.registerActivitiesImplementations(new RecordingActivity());
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class, options());
            WorkflowClient.start(
                    workflow::deliverMission, "mission-legacy-normal");
            WorkflowStub.fromTyped(workflow).getResult(Void.class);
            history = environment.getWorkflowExecutionHistory(
                    WorkflowStub.fromTyped(workflow).getExecution());
        }

        assertDoesNotThrow(() -> WorkflowReplayer.replayWorkflowExecution(
                history, NormalDeliveryWorkflowImpl.class));
    }

    @Test
    void replaysLegacyStormTimeoutHistoryAfterReconnectionChanges()
            throws Exception {
        WorkflowExecutionHistory history;
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    LegacyDroneMissionWorkflow.class);
            worker.registerActivitiesImplementations(new RecordingActivity());
            environment.start();

            DroneMissionWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            DroneMissionWorkflow.class, options());
            WorkflowClient.start(
                    workflow::handleDroneOffline,
                    "mission-legacy-storm", "DRONE-005", 1L);
            WorkflowStub.fromTyped(workflow).getResult(Void.class);
            history = environment.getWorkflowExecutionHistory(
                    WorkflowStub.fromTyped(workflow).getExecution());
        }

        assertDoesNotThrow(() -> WorkflowReplayer.replayWorkflowExecution(
                history, DroneMissionWorkflowImpl.class));
    }

    private WorkflowOptions options() {
        return WorkflowOptions.newBuilder()
                .setTaskQueue(TASK_QUEUE)
                .setWorkflowId(UUID.randomUUID().toString())
                .build();
    }
}
