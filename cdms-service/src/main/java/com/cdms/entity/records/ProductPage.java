package com.cdms.entity.records;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProductPage(List<VietfulProduct> items, String nextCursor) {
}

