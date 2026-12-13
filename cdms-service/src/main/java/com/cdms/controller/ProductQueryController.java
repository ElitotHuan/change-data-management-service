package com.cdms.controller;

import com.cdms.entity.ProductChange;
import com.cdms.entity.records.ProductRows;

import com.cdms.repository.ProductChangeRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Read API over the change database: current state, keyset-paged, and the full change history of a product.
 */
@RestController
@RequestMapping("/api/v1/products")
public class ProductQueryController {

    private final ProductChangeRepository changes;

    public ProductQueryController(ProductChangeRepository changes) {
        this.changes = changes;
    }

    /**
     * Current version of every product, ordered by productId. Continue with {@code afterProductId=<last id>}.
     */
    @GetMapping
    public List<ProductRows.Version> current(@RequestParam(defaultValue = "100") int limit,
                                             @RequestParam(required = false) Integer afterProductId) {
        Pageable page = PageRequest.of(0, Math.min(Math.max(limit, 1), 1000));
        List<ProductChange> rows = afterProductId == null
                ? changes.currentFirstPage(page)
                : changes.currentAfter(afterProductId, page);
        return rows.stream().map(ProductRows::of).toList();
    }

    @GetMapping("/{productId}")
    public ProductRows.Version one(@PathVariable Long productId) {
        return changes.findCurrent(productId).map(ProductRows::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown product " + productId));
    }

    /**
     * Every stored version of the product, oldest first (a sku rename shows up as a normal version).
     */
    @GetMapping("/{productId}/history")
    public List<ProductRows.Version> history(@PathVariable Long productId) {
        return changes.findByProductIdOrderByVersionAsc(productId).stream().map(ProductRows::of).toList();
    }

    /**
     * The product that currently carries this sku.
     */
    @GetMapping("/by-sku/{sku}")
    public ProductRows.Version bySku(@PathVariable String sku) {
        return changes.findCurrentBySku(sku).stream().findFirst().map(ProductRows::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no current product with sku " + sku));
    }
}
