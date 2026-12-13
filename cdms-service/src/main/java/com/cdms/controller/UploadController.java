package com.cdms.controller;

import com.cdms.service.UploadJobStore;
import com.cdms.entity.records.UploadResult;
import com.cdms.upload.UploadService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Mechanism 3: {@code POST /api/v1/uploads/products} with multipart field "file" (.xlsx). */
@RestController
@RequestMapping("/api/v1/uploads")
public class UploadController {

    private final UploadService service;
    private final UploadJobStore jobs;

    public UploadController(UploadService service, UploadJobStore jobs) {
        this.service = service;
        this.jobs = jobs;
    }

    @PostMapping(value = "/products", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UploadResult upload(@RequestParam("file") MultipartFile file) {
        return service.process(file);
    }

    @GetMapping("/{id}")
    public UploadJobStore.Job job(@PathVariable UUID id) {
        return jobs.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown upload " + id));
    }
}
