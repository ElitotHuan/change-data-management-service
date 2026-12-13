package com.cdms.simulator.vietful;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface VietfulProductRepository extends JpaRepository<VietfulProductEntity, Long> {

    /** SELECT ... FOR UPDATE: writers of the same product queue up, which keeps updatedAt strictly increasing. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from VietfulProductEntity p where p.productId = :productId")
    Optional<VietfulProductEntity> lockById(@Param("productId") Long productId);

    /** First page of the change feed: updatedAt >= since, ordered by (updatedAt, productId). */
    @Query("select p from VietfulProductEntity p where p.updatedAt >= :since order by p.updatedAt asc, p.productId asc")
    List<VietfulProductEntity> feedSince(@Param("since") Instant since, Pageable page);

    /** Following pages: keyset pagination strictly after the (updatedAt, productId) of the last item delivered. */
    @Query("select p from VietfulProductEntity p where p.updatedAt > :cursorTs "
            + "or (p.updatedAt = :cursorTs and p.productId > :cursorId) order by p.updatedAt asc, p.productId asc")
    List<VietfulProductEntity> feedAfter(@Param("cursorTs") Instant cursorTs, @Param("cursorId") Long cursorId,
                                         Pageable page);

    @Query(value = "select * from vietful_product order by random() limit :n", nativeQuery = true)
    List<VietfulProductEntity> randomSample(@Param("n") int n);

    @Query("select p.productId from VietfulProductEntity p")
    List<Long> findAllIds();

    /** nextval() writes, so this must not run in the read-only transaction repository queries get by default. */
    @Transactional
    @Query(value = "select cast(nextval('vietful_product_id_seq') as integer)", nativeQuery = true)
    Long nextProductId();


}
