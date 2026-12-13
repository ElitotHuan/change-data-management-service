package com.cdms.simulator.vietful;


import com.cdms.simulator.utils.Util;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

@Service
public class VietfulProductService {

    private final VietfulProductRepository repository;

    private final VietfulProductMapper mapper;

    public VietfulProductService(VietfulProductRepository repository, VietfulProductMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    /** The next product id (the real table has no default for product_id, the emulator uses a sequence). */
    public Long nextProductId() {
        return repository.nextProductId();
    }

    public List<Long> allIds() {
        return repository.findAllIds();
    }

    /**
     * Empty when the sku already exists. Not transactional itself, so a lost insert race is caught cleanly here.
     */
    public Optional<VietfulProduct> create(VietfulProduct product) {
        if (repository.existsById(product.productId())) {
            return Optional.empty();
        }
        try {
            VietfulProductEntity saved = repository.saveAndFlush(mapper.toNewEntity(product));
            return Optional.of(mapper.toRecord(saved));
        } catch (DataIntegrityViolationException e) {
            return Optional.empty();
        }
    }

    /**
     * Replaces all business fields of an existing product; empty when the sku is unknown.
     */
    @Transactional
    public Optional<VietfulProduct> update(Long productId, VietfulProduct changes) {
        return repository.lockById(productId).map(entity -> {
            mapper.apply(changes, entity);
            return mapper.toRecord(entity);
        });
    }

    /**
     * Bumps updatedAt without changing any business field (a "no-op write", common in real systems).
     */
    @Transactional
    public Optional<VietfulProduct> touch(Long productId) {
        return repository.lockById(productId).map(mapper::toRecord);
    }

    public Optional<VietfulProduct> find(Long productId) {
        return Optional.of(repository.findById(productId).map(mapper::toRecord)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown id " + productId)));
    }

    public long count() {
        return repository.count();
    }

    public List<VietfulProduct> findAll() {
        return repository.findAll(Sort.by("productId")).stream().map(mapper::toRecord).toList();
    }

    public List<VietfulProduct> sample(int n) {
        return repository.randomSample(n).stream().map(mapper::toRecord).toList();
    }

    /**
     * Keyset pagination ordered by (updatedAt, sku): stable while products change underneath the reader, unlike
     * page-number pagination. First page: updatedAt >= updatedFrom. Next pages: pass the returned cursor.
     */
    public ProductPage page(Instant updatedFrom, String cursor, int limit) {
        int n = Math.clamp(limit, 1, 1000);
        PageRequest window = PageRequest.of(0, n + 1);          // one extra row tells whether there is a next page
        List<VietfulProductEntity> rows;
        if (cursor == null || cursor.isBlank()) {
            rows = repository.feedSince(updatedFrom == null ? Instant.EPOCH : updatedFrom, window);
        } else {
            String[] c = Util.decode(cursor);
            rows = repository.feedAfter(Instant.parse(c[0]), Long.parseLong(c[1]), window);
        }
        boolean more = rows.size() > n;
        List<VietfulProduct> items = new ArrayList<>(Math.min(rows.size(), n));
        for (VietfulProductEntity e : rows.subList(0, Math.min(rows.size(), n))) {
            items.add(mapper.toRecord(e));
        }
        String next = null;
        if (more) {
            VietfulProduct last = items.getLast();
            next = encode(last.updatedAt(), last.productId());
        }
        return new ProductPage(items, next);
    }

    private String encode(Instant updatedAt, Long productId) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((updatedAt + "|" + productId).getBytes(StandardCharsets.UTF_8));
    }



}
