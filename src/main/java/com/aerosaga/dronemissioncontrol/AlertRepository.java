package com.aerosaga.dronemissioncontrol;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRepository extends JpaRepository<AlertEntity, String> {

    List<AlertEntity> findAllByOrderByTimestampDesc();

    long countByReadFalse();

    boolean existsByTypeAndDroneIdAndReadFalse(String type, String droneId);

    boolean existsByTypeAndMissionIdAndReadFalse(String type, String missionId);
}
