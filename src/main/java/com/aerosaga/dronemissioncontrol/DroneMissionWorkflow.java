package com.aerosaga.dronemissioncontrol;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;
import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;

@WorkflowInterface
public interface DroneMissionWorkflow {

    @WorkflowMethod
    void handleDroneOffline(
            String missionId,
            String droneId,
            long waitSeconds);

    @SignalMethod
    void requestAbort();

    @SignalMethod
    void requestCancel();

    @SignalMethod
    void requestReconnected();

    @SignalMethod
    default void requestDeliveryArrived() {
    }

    @SignalMethod
    default void requestReturnedToBase() {
    }

    @SignalMethod
    default void requestReturnToBase() {
    }

    @QueryMethod
    String getWorkflowState();
}
