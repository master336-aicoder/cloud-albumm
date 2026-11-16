package com.cloudalbum.storage.adapter.s3;

import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.storage.adapter.support.AdapterConfig;
import com.cloudalbum.storage.adapter.support.BoundedInputStream;
import com.cloudalbum.storage.adapter.support.RemotePath;
import com.cloudalbum.storage.spi.ConnectionTestResult;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageCapabilities;
import com.cloudalbum.storage.spi.StorageEntry;
import com.cloudalbum.storage.spi.StorageErrorCode;
import com.cloudalbum.storage.spi.StorageException;
import com.cloudalbum.storage.spi.WriteMode;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.CommonPrefix;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadResponse;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * S3 兼容适配器：ListObjectsV2 分页、Range 读取、Multipart 上传、Copy+Delete 移动。
 * 兼容 AWS S3 / MinIO / OSS / R2 等（自定义 Endpoint 与 path-style）。
 */
public class S3StorageAdapter implements StorageAdapter {

    private static final long MULTIPART_THRESHOLD = 8L * 1024 * 1024;
    private static final long PART_SIZE = 16L * 1024 * 1024;
    private static final int MAX_PAGES = 50;

    private final AdapterConfig config;
    private final String bucket;
    private final String basePath;
    private final boolean readOnly;
    private final S3Client client;

    public S3StorageAdapter(String rootPath, AdapterConfig config, boolean readOnly) {
        this.config = config;
        this.readOnly = readOnly;
        this.bucket = config.required("bucket");
        this.basePath = RemotePath.normalize(rootPath);
        String region = config.str("region", "us-east-1");
        String endpoint = config.str("endpoint");
        String accessKey = config.str("accessKey");
        String secretKey = config.str("secretKey");

        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(region))
                .forcePathStyle(config.bool("pathStyle", false))
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofMillis(config.intVal("timeoutMs", 10_000)))
                        .socketTimeout(Duration.ofMillis(config.intVal("readTimeoutMs", 60_000))));
        if (endpoint != null && !endpoint.isBlank()) {
            builder.endpointOverride(URI.create(endpoint));
        }
        if (accessKey != null && !accessKey.isBlank() && secretKey != null) {
            builder.credentialsProvider(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(accessKey, secretKey)));
        } else {
            builder.credentialsProvider(DefaultCredentialsProvider.create());
        }
        this.client = builder.build();
    }

    @Override
    public String protocol() {
        return "s3";
    }

    @Override
    public StorageCapabilities capabilities() {
        return new StorageCapabilities(!readOnly, !readOnly, !readOnly, true, true, true, true, 1024, 8);
    }

    @Override
    public ConnectionTestResult test() {
        long start = System.nanoTime();
        try {
            client.listObjectsV2(ListObjectsV2Request.builder()
                    .bucket(bucket).prefix(prefixOf("")).maxKeys(1).build());
            return ConnectionTestResult.ok((System.nanoTime() - start) / 1_000_000);
        } catch (S3Exception e) {
            StorageException mapped = map(e);
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    mapped.storageCode().name(), mapped.protocolDetail());
        } catch (RuntimeException e) {
            StorageException mapped = map(e);
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    mapped.storageCode().name(), mapped.protocolDetail());
        }
    }

    @Override
    public List<StorageEntry> list(String path, ListOptions options) {
        ListOptions opt = (options == null ? ListOptions.firstPage() : options).normalize();
        String relative = RemotePath.normalize(path);
        String prefix = prefixOf(relative);
        List<StorageEntry> entries = new ArrayList<>();
        String continuationToken = null;
        try {
            int pages = 0;
            do {
                ListObjectsV2Response response = client.listObjectsV2(ListObjectsV2Request.builder()
                        .bucket(bucket)
                        .prefix(prefix)
                        .delimiter("/")
                        .maxKeys(Math.min(Math.max(opt.limit(), 1000), 1000))
                        .continuationToken(continuationToken)
                        .build());
                for (CommonPrefix commonPrefix : response.commonPrefixes()) {
                    String childPrefix = commonPrefix.prefix();
                    String name = trimTrailing(relativePrefix(childPrefix));
                    if (isSelf(relative, name)) {
                        continue;
                    }
                    if (!opt.includeHidden() && name.startsWith(".")) {
                        continue;
                    }
                    String entryPath = relative.isEmpty() ? name : relative + "/" + name;
                    entries.add(new StorageEntry(entryPath, name, true, 0, null, null, null));
                }
                for (S3Object object : response.contents()) {
                    String key = object.key();
                    if (key.endsWith("/")) {
                        continue;
                    }
                    String childKey = relativePrefix(key);
                    String name = RemotePath.name(childKey);
                    if (name.isEmpty()) {
                        continue;
                    }
                    if (!opt.includeHidden() && name.startsWith(".")) {
                        continue;
                    }
                    String entryPath = relative.isEmpty() ? name : relative + "/" + name;
                    entries.add(new StorageEntry(entryPath, name, false, object.size() == null ? 0 : object.size(),
                            object.lastModified(), object.eTag(), null));
                }
                continuationToken = Boolean.TRUE.equals(response.isTruncated())
                        ? response.nextContinuationToken() : null;
                pages++;
            } while (continuationToken != null && entries.size() < Math.max(opt.limit() * 4, 1000)
                    && pages < MAX_PAGES);

            entries.sort(Comparator.comparing(StorageEntry::name, String.CASE_INSENSITIVE_ORDER));
            int start = 0;
            if (opt.afterKey() != null) {
                for (int i = 0; i < entries.size(); i++) {
                    if (entries.get(i).name().equals(opt.afterKey())) {
                        start = i + 1;
                        break;
                    }
                }
            }
            int end = Math.min(entries.size(), start + opt.limit());
            return entries.subList(Math.min(start, entries.size()), end);
        } catch (S3Exception e) {
            throw map(e);
        }
    }

    @Override
    public StorageEntry stat(String path) {
        String relative = RemotePath.normalize(path);
        if (relative.isEmpty()) {
            return new StorageEntry("", "/", true, 0, null, null, null);
        }
        String key = keyOf(relative);
        try {
            var head = client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return new StorageEntry(relative, RemotePath.name(relative), false,
                    head.contentLength() == null ? 0 : head.contentLength(), head.lastModified(), head.eTag(), null);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                if (prefixExists(key + "/")) {
                    return new StorageEntry(relative, RemotePath.name(relative), true, 0, null, null, null);
                }
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "对象不存在：" + key);
            }
            throw map(e);
        }
    }

    @Override
    public InputStream openRead(String path, ByteRange range) {
        String key = keyOf(RemotePath.normalize(path));
        try {
            GetObjectRequest.Builder builder = GetObjectRequest.builder().bucket(bucket).key(key);
            if (range != null) {
                builder.range("bytes=" + range.startInclusive() + "-" + range.endInclusive());
            }
            ResponseInputStream<GetObjectResponse> stream = client.getObject(builder.build());
            long length = range != null ? range.length() : stream.response().contentLength();
            return new BoundedInputStream(stream, length < 0 ? Long.MAX_VALUE : length, in -> {
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
            });
        } catch (S3Exception e) {
            throw map(e);
        }
    }

    @Override
    public OutputStream openWrite(String path, WriteMode mode) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String relative = RemotePath.normalize(path);
        String key = keyOf(relative);
        try {
            if (mode == WriteMode.CREATE && objectExists(key)) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "对象已存在：" + key);
            }
            Path temp = Files.createTempFile("cloudalbum-s3-", ".upload");
            temp.toFile().deleteOnExit();
            OutputStream fileOut = Files.newOutputStream(temp);
            return new java.io.FilterOutputStream(fileOut) {
                @Override
                public void close() throws IOException {
                    super.close();
                    try {
                        upload(key, temp);
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                }
            };
        } catch (IOException e) {
            throw new StorageException(StorageErrorCode.IO_ERROR, true, "S3 临时文件写入失败：" + e.getMessage());
        }
    }

    @Override
    public void delete(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String key = keyOf(RemotePath.normalize(path));
        try {
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "对象不存在：" + key);
            }
            throw map(e);
        }
    }

    @Override
    public void mkdir(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String key = keyOf(RemotePath.normalize(path)) + "/";
        try {
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).build(), RequestBody.empty());
        } catch (S3Exception e) {
            throw map(e);
        }
    }

    @Override
    public void move(String from, String to) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String source = keyOf(RemotePath.normalize(from));
        String target = keyOf(RemotePath.normalize(to));
        try {
            client.copyObject(builder -> builder.sourceBucket(bucket).sourceKey(source)
                    .destinationBucket(bucket).destinationKey(target).build());
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(source).build());
        } catch (S3Exception e) {
            throw map(e);
        }
    }

    @Override
    public String describe(String path) {
        return "s3://" + bucket + "/" + keyOf(RemotePath.normalize(path));
    }

    @Override
    public void close() {
        client.close();
    }

    private void upload(String key, Path file) throws IOException {
        long size = Files.size(file);
        if (size <= MULTIPART_THRESHOLD) {
            try {
                client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).build(), RequestBody.fromFile(file));
            } catch (S3Exception e) {
                throw map(e);
            }
            return;
        }
        multipartUpload(key, file, size);
    }

    private void multipartUpload(String key, Path file, long size) throws IOException {
        CreateMultipartUploadResponse created = client.createMultipartUpload(
                CreateMultipartUploadRequest.builder().bucket(bucket).key(key).build());
        String uploadId = created.uploadId();
        List<CompletedPart> parts = new ArrayList<>();
        try {
            long offset = 0;
            int partNumber = 1;
            while (offset < size) {
                long length = Math.min(PART_SIZE, size - offset);
                try (FileInputStream fin = new FileInputStream(file.toFile())) {
                    fin.getChannel().position(offset);
                    InputStream partStream = BoundedInputStream.of(fin, length);
                    var response = client.uploadPart(UploadPartRequest.builder()
                                    .bucket(bucket).key(key).uploadId(uploadId)
                                    .partNumber(partNumber).contentLength(length).build(),
                            RequestBody.fromInputStream(partStream, length));
                    parts.add(CompletedPart.builder().partNumber(partNumber).eTag(response.eTag()).build());
                }
                offset += length;
                partNumber++;
            }
            client.completeMultipartUpload(CompleteMultipartUploadRequest.builder()
                    .bucket(bucket).key(key).uploadId(uploadId)
                    .multipartUpload(CompletedMultipartUpload.builder().parts(parts).build())
                    .build());
        } catch (S3Exception e) {
            try {
                client.abortMultipartUpload(builder -> builder.bucket(bucket).key(key).uploadId(uploadId).build());
            } catch (RuntimeException ignored) {
            }
            throw map(e);
        }
    }

    private boolean objectExists(String key) {
        try {
            client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (S3Exception e) {
            return false;
        }
    }

    private boolean prefixExists(String prefix) {
        try {
            return !client.listObjectsV2(ListObjectsV2Request.builder()
                    .bucket(bucket).prefix(prefix).maxKeys(1).build()).contents().isEmpty();
        } catch (S3Exception e) {
            throw map(e);
        }
    }

    private String keyOf(String relative) {
        return basePath.isEmpty() ? relative : relative.isEmpty() ? basePath : basePath + "/" + relative;
    }

    private String prefixOf(String relative) {
        String key = keyOf(relative);
        return key.isEmpty() ? "" : key + "/";
    }

    private String relativePrefix(String key) {
        return basePath.isEmpty() ? key : key.substring(Math.min(key.length(), basePath.length() + 1));
    }

    private boolean isSelf(String relative, String name) {
        return name.isEmpty() || name.equals(RemotePath.name(relative));
    }

    private String trimTrailing(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private StorageException map(S3Exception e) {
        int status = e.statusCode();
        String code = e.awsErrorDetails() == null ? "" : e.awsErrorDetails().errorCode();
        String message = e.awsErrorDetails() == null ? e.getMessage() : e.awsErrorDetails().errorMessage();
        if (status == 401) {
            return new StorageException(StorageErrorCode.AUTH_FAILED, false, "S3 认证失败：" + message);
        }
        if (status == 403) {
            return new StorageException(StorageErrorCode.PERMISSION_DENIED, false, "S3 权限不足：" + message);
        }
        if (status == 404 || "NoSuchKey".equals(code) || e instanceof NoSuchKeyException) {
            return new StorageException(StorageErrorCode.NOT_FOUND, false, "S3 对象不存在：" + message);
        }
        if (status == 507 || "InsufficientStorage".equals(code)) {
            return new StorageException(StorageErrorCode.QUOTA_EXCEEDED, false, "S3 空间不足");
        }
        if (status >= 500 || status == 429) {
            return new StorageException(StorageErrorCode.RATE_LIMITED, true, "S3 服务端异常：" + message);
        }
        return new StorageException(StorageErrorCode.IO_ERROR, true, "S3 操作失败(" + status + ")：" + message);
    }

    private StorageException map(RuntimeException e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return new StorageException(StorageErrorCode.CONNECT_TIMEOUT, true, "S3 连接失败：" + message);
    }
}