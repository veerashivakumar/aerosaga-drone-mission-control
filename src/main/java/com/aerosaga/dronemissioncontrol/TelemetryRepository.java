package com.aerosaga.dronemissioncontrol;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TelemetryRepository
        extends JpaRepository<TelemetryEntity, String> {
}
