package com.aerosaga.dronemissioncontrol;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;
import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;

@WorkflowInterface
public interface NormalDeliveryWorkflow {

    @WorkflowMethod
    void deliverMission(String missionId);

    @SignalMethod
    void requestAbort();

    @SignalMethod
    void requestCancel();

    @SignalMethod
    void requestOffline(long reconnectionTimeoutSeconds);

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
