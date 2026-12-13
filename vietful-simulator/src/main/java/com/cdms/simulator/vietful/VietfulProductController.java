package com.cdms.simulator.vietful;


import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Emulation of the Vietful "Products" API (limited feature set): list changed products with keyset pagination,
 * read, create and update one. Every write triggers a webhook callback.
 */
@RestController
@RequestMapping("/api/v1/products")
public class VietfulProductController {

    private final VietfulProductService service;

    public VietfulProductController(VietfulProductService service) {
        this.service = service;
    }

    /**
     * Products with updatedAt >= updatedFrom ordered by (updatedAt, sku); follow {@code nextCursor} for more.
     */
    @GetMapping
    public ResponseEntity<ProductPage> list(@RequestParam(required = false) String updatedFrom,
                                            @RequestParam(required = false) String cursor,
                                            @RequestParam(defaultValue = "100") int limit) {
        try {
            Instant from = updatedFrom == null || updatedFrom.isBlank() ? null : Instant.parse(updatedFrom);
            return ResponseEntity.ok(service.page(from, cursor, limit));
        } catch (DateTimeParseException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid updatedFrom or cursor");
        }
    }

    @GetMapping("/{productId}")
    public ResponseEntity<Optional<VietfulProduct>> one(@PathVariable Long productId) {
        return ResponseEntity.ok(service.find(productId));
    }


    @PostMapping
    public VietfulProduct create(@RequestBody VietfulProduct product) {
        if (product.sku() == null || product.sku().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sku is required");
        }
        return service.create(product)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "product id or sku already exists"));
    }

    @PutMapping("/{productId}")
    public VietfulProduct update(@PathVariable Long productId, @RequestBody VietfulProduct product) {
        if (product.sku() == null || product.sku().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sku is required");
        }
        try {
            return service.update(productId, product)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown product " + productId));
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "sku already used by another product");
        }
    }
}
