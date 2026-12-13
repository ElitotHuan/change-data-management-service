package com.cdms.repository;

import com.cdms.entity.UploadJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public interface UploadJobRepository extends JpaRepository<UploadJob, UUID> {

    /** Marks jobs that were still RUNNING when the process died. @return how many were marked */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update UploadJob j set j.status = 'FAILED', j.error = 'interrupted by restart', "
            + "j.finishedAt = :finishedAt where j.status = 'RUNNING'")
    int failRunningJobs(@Param("finishedAt") Instant finishedAt);
}
