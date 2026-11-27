package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowFailedException;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;

class MissionWorkflowTests {

    private static final String TASK_QUEUE = "MISSION_TERMINAL_COMMAND_TESTS";

    private static final class RecordingActivity
            implements MissionStatusActivity {

        private final List<String> statuses = new ArrayList<>();
        private final List<String> recoveryOutcomes = new ArrayList<>();
        private final CountDownLatch inProgress = new CountDownLatch(1);
        private final CountDownLatch resumed = new CountDownLatch(1);
        private final CountDownLatch paused = new CountDownLatch(1);
        private final CountDownLatch returningToBase = new CountDownLatch(1);
        private int inProgressCount;
        private boolean failOnInProgress;
        private String failureCode;

        @Override
        public void markInProgress(String missionId) {
            if (failOnInProgress) {
                throw new IllegalStateException("Activity failed");
            }
            statuses.add("IN_PROGRESS");
            inProgressCount++;
            if (inProgressCount == 1) {
                inProgress.countDown();
            } else {
                resumed.countDown();
            }
        }

        @Override
        public void markReturningToBase(String missionId) {
            statuses.add("RETURNING_TO_BASE");
            returningToBase.countDown();
        }

        @Override
        public void markCompleted(String missionId) {
            statuses.add("COMPLETED");
        }

        @Override
        public void markAborted(String missionId) {
            statuses.add("ABORTED");
        }

        @Override
        public void markCancelled(String missionId) {
            statuses.add("CANCELLED");
        }

        @Override
        public void markPaused(String missionId) {
            statuses.add("PAUSED");
            paused.countDown();
        }

        @Override
        public void markFailed(String missionId, String failureCode) {
            this.failureCode = failureCode;
            statuses.add("FAILED");
        }

        @Override
        public void markRecoveryOutcome(
                String missionId, String outcome, String details) {
            recoveryOutcomes.add(outcome);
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

    @Test
    void abortReturnsDroneToBaseAndMarksMissionAborted() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            options());
            WorkflowClient.start(workflow::deliverMission, "mission-abort");
            await(activity.inProgress);
            workflow.requestAbort();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("IN_PROGRESS", "RETURNING_TO_BASE", "ABORTED"),
                    activity.statuses);
        }
    }

    @Test
    void cancelMarksMissionCancelledWithoutCompletingIt() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            options());
            WorkflowClient.start(workflow::deliverMission, "mission-cancel");
            await(activity.inProgress);
            workflow.requestCancel();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertTrue(activity.statuses.contains("CANCELLED"));
            assertFalse(activity.statuses.contains("COMPLETED"));
        }
    }

    @Test
    void normalMissionWaitsForSimulatedDestinationArrival() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class, options());
            WorkflowClient.start(
                    workflow::deliverMission,
                    "mission-arrival-required");

            await(activity.inProgress);
            assertEquals(List.of("IN_PROGRESS"), activity.statuses);
            assertEquals("IN_PROGRESS", workflow.getWorkflowState());

            workflow.requestDeliveryArrived();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("IN_PROGRESS", "RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
        }
    }

    @Test
    void returnToBaseIsDistinctFromAbortAndCompletesSafely() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            options());
            WorkflowClient.start(
                    workflow::deliverMission,
                    "mission-return-to-base");
            await(activity.inProgress);
            workflow.requestReturnToBase();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("IN_PROGRESS", "RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
        }
    }

    @Test
    void stormAbortReturnsDroneToBaseAndMarksMissionAborted() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    DroneMissionWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            DroneMissionWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            DroneMissionWorkflow.class,
                            options());
            WorkflowClient.start(
                    workflow::handleDroneOffline,
                    "mission-storm-abort", "DRONE-001", 60L);
            workflow.requestAbort();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("RETURNING_TO_BASE", "ABORTED"),
                    activity.statuses);
        }
    }

    @Test
    void stormCancellationMarksMissionCancelled() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    DroneMissionWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            DroneMissionWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            DroneMissionWorkflow.class,
                            options());
            WorkflowClient.start(
                    workflow::handleDroneOffline,
                    "mission-storm-cancel", "DRONE-002", 60L);
            workflow.requestCancel();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(List.of("CANCELLED"), activity.statuses);
        }
    }

    @Test
    void stormReconnectionResumesDelivery() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    DroneMissionWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            DroneMissionWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            DroneMissionWorkflow.class, options());
            WorkflowClient.start(
                    workflow::handleDroneOffline,
                    "mission-storm-reconnect", "DRONE-003", 60L);
            workflow.requestReconnected();
            await(activity.inProgress);
            workflow.requestDeliveryArrived();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("IN_PROGRESS", "RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
        }
    }

    @Test
    void stormTimeoutReturnsDroneToBase() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    DroneMissionWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            DroneMissionWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            DroneMissionWorkflow.class, options());
            WorkflowClient.start(
                    workflow::handleDroneOffline,
                    "mission-storm-timeout", "DRONE-004", 1L);
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
            assertEquals(List.of("FAILED"), activity.recoveryOutcomes);
        }
    }

    @Test
    void stormReturnToBaseBeforeReconnectionDoesNotClaimRecoveryFailure() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    DroneMissionWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            DroneMissionWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            DroneMissionWorkflow.class, options());
            WorkflowClient.start(
                    workflow::handleDroneOffline,
                    "mission-storm-return", "DRONE-005", 60L);
            workflow.requestReturnToBase();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("NOT_ATTEMPTED"),
                    activity.recoveryOutcomes);
            assertEquals(
                    List.of("RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
        }
    }

    @Test
    void normalReturnToBaseDuringOfflineWaitIsHonored()
            throws InterruptedException {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class, options());
            WorkflowClient.start(
                    workflow::deliverMission,
                    "mission-normal-offline-return");
            workflow.requestOffline(60L);
            await(activity.paused);
            workflow.requestReturnToBase();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("IN_PROGRESS", "PAUSED",
                            "RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
            assertEquals(
                    List.of("NOT_ATTEMPTED"),
                    activity.recoveryOutcomes);
        }
    }

    @Test
    void normalMissionRecoversAfterTelemetryReconnects() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class, options());
            WorkflowClient.start(workflow::deliverMission,
                    "mission-normal-reconnect");
            workflow.requestOffline(5);
            await(activity.paused);
            workflow.requestReconnected();
            await(activity.resumed);
            workflow.requestDeliveryArrived();
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("IN_PROGRESS", "PAUSED", "IN_PROGRESS",
                            "RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
            assertEquals(List.of("SUCCEEDED"), activity.recoveryOutcomes);
        }
    }

    @Test
    void normalMissionTimeoutReturnsToBase() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class, options());
            WorkflowClient.start(workflow::deliverMission,
                    "mission-normal-timeout");
            workflow.requestOffline(1);
            await(activity.paused);
            await(activity.returningToBase);
            workflow.requestReturnedToBase();
            WorkflowStub.fromTyped(workflow).getResult(Void.class);

            assertEquals(
                    List.of("IN_PROGRESS", "PAUSED",
                            "RETURNING_TO_BASE", "COMPLETED"),
                    activity.statuses);
            assertEquals(List.of("FAILED"), activity.recoveryOutcomes);
        }
    }

    @Test
    void workflowActivityFailureIsPersistedAndRemainsFailed() {
        try (TestWorkflowEnvironment environment =
                     TestWorkflowEnvironment.newInstance()) {
            RecordingActivity activity = new RecordingActivity();
            activity.failOnInProgress = true;
            Worker worker = environment.newWorker(TASK_QUEUE);
            worker.registerWorkflowImplementationTypes(
                    NormalDeliveryWorkflowImpl.class);
            worker.registerActivitiesImplementations(activity);
            environment.start();

            NormalDeliveryWorkflow workflow =
                    environment.getWorkflowClient().newWorkflowStub(
                            NormalDeliveryWorkflow.class, options());
            WorkflowClient.start(workflow::deliverMission,
                    "mission-persist-failure");

            assertThrows(WorkflowFailedException.class,
                    () -> WorkflowStub.fromTyped(workflow)
                            .getResult(Void.class));
            assertEquals(List.of("FAILED"), activity.statuses);
            assertEquals("WORKFLOW_EXECUTION_FAILURE",
                    activity.failureCode);
        }
    }

    private WorkflowOptions options() {
        return WorkflowOptions.newBuilder()
                .setTaskQueue(TASK_QUEUE)
                .setWorkflowId(UUID.randomUUID().toString())
                .build();
    }

    private void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while awaiting workflow state",
                    exception);
        }
    }
}
