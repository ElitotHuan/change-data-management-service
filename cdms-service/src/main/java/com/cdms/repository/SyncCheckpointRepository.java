package com.cdms.repository;

import com.cdms.entity.SyncCheckpoint;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SyncCheckpointRepository extends JpaRepository<SyncCheckpoint, String> {
}
