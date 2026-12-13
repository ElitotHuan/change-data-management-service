package com.cdms.upload;

import com.cdms.config.CdmsProperties;

import com.cdms.config.WriteGate;
import com.cdms.config.constant.Source;
import com.cdms.entity.records.ApplySummary;
import com.cdms.entity.records.UploadResult;
import com.cdms.service.ChangeApplier;
import com.cdms.service.UploadJobStore;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Mechanism 3: Excel upload. The file is streamed in chunks, each chunk is one transaction through the shared write
 * path. If anything fails half-way (CDMS crash, database outage) the chunks already committed stay, and re-uploading
 * the same file is a safe no-op for them: that is the whole recovery story.
 */
@Service
public class UploadService {

    private static final Logger log = LoggerFactory.getLogger(UploadService.class);

    private final ChangeApplier applier;
    private final WriteGate gate;
    private final UploadJobStore jobs;
    private final CdmsProperties props;

    public UploadService(ChangeApplier applier, WriteGate gate, UploadJobStore jobs, CdmsProperties props) {
        this.applier = applier;
        this.gate = gate;
        this.jobs = jobs;
        this.props = props;
    }

    public UploadResult process(MultipartFile file) {
        String fileName = file.getOriginalFilename() == null ? "upload.xlsx" : file.getOriginalFilename();
        if (file.isEmpty() || !fileName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "upload a non-empty .xlsx file in form field 'file'");
        }
        UUID jobId = UUID.randomUUID();
        boolean jobStarted = false;
        Path tmp = null;
        try {
            tmp = Files.createTempFile("cdms-upload-", ".xlsx");
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            jobs.start(jobId, fileName, sha256(tmp));
            jobStarted = true;

            Instant startedAt = Instant.now();
            AtomicReference<ApplySummary> total = new AtomicReference<>(ApplySummary.EMPTY);
            ExcelProductReader.Result read = ExcelProductReader.read(tmp, startedAt, props.upload().chunkSize(),
                    chunk -> total.accumulateAndGet(
                            gate.run(() -> applier.apply(chunk, Source.EXCEL, startedAt)), ApplySummary::plus));

            ApplySummary summary = total.get().plus(ApplySummary.invalidRows(read.invalidRows()));
            jobs.complete(jobId, read.rowsRead(), summary);
            log.info("Upload {} ({}): {} rows -> {}", jobId, fileName, read.rowsRead(), summary);
            return new UploadResult(jobId, fileName, "COMPLETED", read.rowsRead(), summary, read.errors());
        } catch (IOException | OpenXML4JException | SAXException | IllegalArgumentException e) {
            failQuietly(jobId, jobStarted, e);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "cannot read the workbook: " + e.getMessage());
        } catch (RuntimeException e) {
            // database down, overloaded, ...: the client retries; committed chunks are already safe
            failQuietly(jobId, jobStarted, e);
            throw e;
        } finally {
            deleteQuietly(tmp);
        }
    }

    private void failQuietly(UUID jobId, boolean jobStarted, Exception cause) {
        if (!jobStarted) {
            return;
        }
        try {
            jobs.fail(jobId, cause.getClass().getSimpleName() + ": " + cause.getMessage());
        } catch (RuntimeException ignored) {
            // the database may be what failed
        }
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // temp file, the OS will clean it up
        }
    }
}
