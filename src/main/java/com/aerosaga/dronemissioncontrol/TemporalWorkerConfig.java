package com.aerosaga.dronemissioncontrol;

import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TemporalWorkerConfig {

    public static final String TASK_QUEUE = "DRONE_MISSION_QUEUE";

    @Value("${aerosaga.temporal.task-queue:DRONE_MISSION_QUEUE}")
    private String taskQueue = TASK_QUEUE;

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(
            prefix = "aerosaga.temporal",
            name = "local",
            havingValue = "true")
    public WorkflowServiceStubs workflowServiceStubs() {
        return WorkflowServiceStubs.newLocalServiceStubs();
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(
            prefix = "aerosaga.temporal",
            name = "local",
            havingValue = "false",
            matchIfMissing = true)
    public WorkflowServiceStubs remoteWorkflowServiceStubs(
            @Value("${aerosaga.temporal.target:127.0.0.1:7233}") String target) {
        return WorkflowServiceStubs.newServiceStubs(
                WorkflowServiceStubsOptions.newBuilder()
                        .setTarget(target)
                        .build());
    }

    @Bean
    public WorkflowClient workflowClient(WorkflowServiceStubs serviceStubs) {
        return WorkflowClient.newInstance(serviceStubs);
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnProperty(
            prefix = "aerosaga.temporal.worker",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true
    )
    public WorkerFactory workerFactory(
            WorkflowClient client,
            MissionStatusActivityImpl activityImpl) {

        WorkerFactory factory = WorkerFactory.newInstance(client);
        Worker worker = factory.newWorker(taskQueue);

        worker.registerWorkflowImplementationTypes(
                DroneMissionWorkflowImpl.class,
                NormalDeliveryWorkflowImpl.class,
                FleetMissionWorkflowImpl.class);
        worker.registerActivitiesImplementations(activityImpl);

        return factory;
    }
}
