package com.cdms.repository;

import com.cdms.entity.ProductChange;
import com.cdms.entity.ProductChangeId;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductChangeRepository extends JpaRepository<ProductChange, ProductChangeId> {
    /** Every stored version of the product, oldest first. */
    List<ProductChange> findByProductIdOrderByVersionAsc(Long productId);

    /** The current version of every product (the version the head points to), ordered by productId. */
    @Query("select c from ProductChange c join ProductHead h on h.productId = c.productId and h.version = c.version "
            + "order by c.productId")
    List<ProductChange> currentFirstPage(Pageable page);

    @Query("select c from ProductChange c join ProductHead h on h.productId = c.productId and h.version = c.version "
            + "where c.productId > :afterProductId order by c.productId")
    List<ProductChange> currentAfter(@Param("afterProductId") int afterProductId, Pageable page);

    @Query("select c from ProductChange c join ProductHead h on h.productId = c.productId and h.version = c.version "
            + "where c.productId = :productId")
    Optional<ProductChange> findCurrent(@Param("productId") Long productId);

    /** The product(s) that currently carry this sku (at most one while Vietful keeps sku unique). */
    @Query("select c from ProductChange c join ProductHead h on h.productId = c.productId and h.version = c.version "
            + "where c.sku = :sku order by c.productId")
    List<ProductChange> findCurrentBySku(@Param("sku") String sku);
}
