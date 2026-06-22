package com.otoil.reporting.export.service.s3;

import com.otoil.reporting.export.config.AwsProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Slf4j
@Service
public class S3UploadServiceImpl implements S3UploadService {

    private final S3Client s3Client;
    private final String bucketName;

    public S3UploadServiceImpl(S3Client s3Client, AwsProperties awsProperties) {
        this.s3Client = s3Client;
        this.bucketName = awsProperties.getS3().getBucketName();
    }

    @Override
    public String upload(Path file, String objectKey) {
        long sizeBytes = fileSize(file);
        log.info("Uploading report to S3: bucket={}, key={}, sizeBytes={}", bucketName, objectKey, sizeBytes);

        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .build();

        s3Client.putObject(request, file);

        log.info("Report successfully uploaded to S3: key={}", objectKey);
        return objectKey;
    }

    private long fileSize(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            log.warn("Could not determine file size for {}: {}", file, e.getMessage());
            return -1;
        }
    }
}