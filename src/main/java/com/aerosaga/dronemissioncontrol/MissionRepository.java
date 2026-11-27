
package com.aerosaga.dronemissioncontrol;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MissionRepository
        extends JpaRepository<MissionEntity, String> {

    List<MissionEntity> findByDroneId(String droneId);

    boolean existsByDroneIdAndStatusIn(
            String droneId,
            List<String> statuses);
}

