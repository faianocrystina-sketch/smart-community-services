package com.community.operations;

import com.community.assistant.BackgroundJobs;
import com.community.reservation.ReservationService;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;

import java.time.LocalDate;

@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "app.operations.scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class OperationsScheduler {
    private final ReservationService reservations;
    private final InspectionService inspections;
    private final OperationsService operations;
    private final BackgroundJobs jobs;

    public OperationsScheduler(
            ReservationService reservations,
            InspectionService inspections,
            OperationsService operations,
            BackgroundJobs jobs) {
        this.reservations = reservations;
        this.inspections = inspections;
        this.operations = operations;
        this.jobs = jobs;
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void tick() {
        jobs.run("reservation-waitlists", reservations::tick);
        jobs.run("inspection-generation", () -> inspections.generateSystem(LocalDate.now()));
        jobs.run("operation-alerts", operations::refreshSystem);
    }
}
