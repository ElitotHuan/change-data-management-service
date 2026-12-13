package com.cdms.simulator.vietful;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

import java.time.Instant;

@Mapper(componentModel = "spring")
public interface VietfulProductMapper {

    /** Creates a brand-new entity marked as new so Spring Data performs an INSERT. */
    @Mapping(target = "isNew", constant = "true")
    VietfulProductEntity toNewEntity(VietfulProduct product);

    /** Updates business fields in-place without overwriting primary key or timestamps. */
    @Mapping(target = "productId", ignore = true)
    @Mapping(target = "sku", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
//    @Mapping(target = "isNew", ignore = true)
    void apply(VietfulProduct source, @MappingTarget VietfulProductEntity target);

    /** Converts persisted entity back to immutable record. */
    VietfulProduct toRecord(VietfulProductEntity entity);
}
