package com.otoil.reporting.export.service.s3;

import java.nio.file.Path;

public interface S3UploadService {

    String upload(Path file, String objectKey);
}