package com.aerosaga.dronemissioncontrol;

import java.util.ArrayList;
import java.util.List;

import io.temporal.workflow.Async;
import io.temporal.workflow.ChildWorkflowOptions;
import io.temporal.workflow.Promise;
import io.temporal.workflow.Workflow;

public class FleetMissionWorkflowImpl
        implements FleetMissionWorkflow {

    private String fleetState = "STARTED";

    @Override
    public String getFleetState() {
        return fleetState;
    }

    @Override
    public void executeFleet(List<String> missionIds) {

        Workflow.getLogger(FleetMissionWorkflowImpl.class)
                .info("Starting fleet with "
                        + missionIds.size() + " missions.");

        fleetState = "RUNNING";

        List<Promise<Void>> childWorkflows = new ArrayList<>();

        for (String missionId : missionIds) {

            NormalDeliveryWorkflow child =
                    Workflow.newChildWorkflowStub(
                            NormalDeliveryWorkflow.class,
                            ChildWorkflowOptions.newBuilder()
                                    .setWorkflowId(
                                            "normal-delivery-" + missionId)
                                    .build());

            Promise<Void> childResult =
                    Async.procedure(child::deliverMission, missionId);

            childWorkflows.add(childResult);
        }

        try {
            Promise.allOf(
                    childWorkflows.toArray(new Promise<?>[0])).get();

            fleetState = "COMPLETED";

            Workflow.getLogger(FleetMissionWorkflowImpl.class)
                    .info("All fleet missions completed.");

        } catch (RuntimeException e) {
            fleetState = "FAILED";
            throw e;
        }
    }
}
