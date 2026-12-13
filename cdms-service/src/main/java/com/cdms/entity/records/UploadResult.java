package com.cdms.entity.records;


import java.util.List;
import java.util.UUID;

public record UploadResult(UUID jobId, String fileName, String status, int rowsRead, ApplySummary summary,
                           List<String> rowErrors) {
}
