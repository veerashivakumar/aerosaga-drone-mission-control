package com.aerosaga.dronemissioncontrol;

import java.util.List;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;
import io.temporal.workflow.QueryMethod;

@WorkflowInterface
public interface FleetMissionWorkflow {

    @WorkflowMethod
    void executeFleet(List<String> missionIds);

    @QueryMethod
    String getFleetState();
}
