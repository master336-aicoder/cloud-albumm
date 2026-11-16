package com.cloudalbum.storage.adapter.smb;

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
import jcifs.CIFSContext;
import jcifs.CIFSException;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbException;
import jcifs.smb.SmbFile;
import jcifs.smb.SmbRandomAccessFile;
import jcifs.smb.SmbFileOutputStream;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

/**
 * SMB 2/3 适配器（jcifs-ng）：共享内相对路径、分页列举、Range 读取。
 */
public class SmbStorageAdapter implements StorageAdapter {

    private static final int STATUS_ACCESS_DENIED = 0xC0000022;
    private static final int STATUS_OBJECT_NAME_NOT_FOUND = 0xC0000034;
    private static final int STATUS_OBJECT_PATH_NOT_FOUND = 0xC000003A;
    private static final int STATUS_OBJECT_NAME_COLLISION = 0xC0000035;
    private static final int STATUS_BAD_NETWORK_NAME = 0xC00000CC;
    private static final int STATUS_LOGON_FAILURE = 0xC000006D;
    private static final int STATUS_ACCOUNT_RESTRICTION = 0xC000006E;

    private final CIFSContext context;
    private final SmbFile root;
    private final String basePath;
    private final String shareUrl;
    private final boolean readOnly;
    private final boolean smb1;

    public SmbStorageAdapter(String rootPath, AdapterConfig config, boolean readOnly) {
        this.readOnly = readOnly;
        this.smb1 = config.bool("smb1", false);

        String host = config.str("host");
        int port = config.intVal("port", 445);
        String share = config.str("share");
        String base = rootPath == null ? "" : rootPath;

        if (base.startsWith("smb://")) {
            URI uri = URI.create(base);
            host = uri.getHost();
            if (uri.getPort() > 0) {
                port = uri.getPort();
            }
            String rawPath = uri.getPath() == null ? "" : uri.getPath();
            String decoded = java.net.URLDecoder.decode(rawPath, java.nio.charset.StandardCharsets.UTF_8);
            String normalized = RemotePath.normalize(decoded);
            int slash = normalized.indexOf('/');
            share = slash < 0 ? normalized : normalized.substring(0, slash);
            base = slash < 0 ? "" : normalized.substring(slash + 1);
        } else {
            base = RemotePath.normalize(base);
        }
        if (host == null || host.isBlank() || share == null || share.isBlank()) {
            throw new StorageException(StorageErrorCode.AUTH_FAILED, false, "SMB 需要 host 与 share 配置");
        }

        this.basePath = base;
        String encodedShare = RemotePath.encodePath(share);
        this.shareUrl = "smb://" + host + (port == 445 ? "" : ":" + port) + "/" + encodedShare + "/";
        String rootUrl = this.shareUrl + (base.isEmpty() ? "" : RemotePath.encodePath(base) + "/");

        Properties props = new Properties();
        props.setProperty("jcifs.smb.client.enableSMB2", "true");
        props.setProperty("jcifs.smb.client.minVersion", "SMB202");
        props.setProperty("jcifs.smb.client.maxVersion", "SMB311");
        props.setProperty("jcifs.smb.client.useSMB2Negotiation", "true");
        props.setProperty("jcifs.smb.client.disableSMB1", smb1 ? "false" : "true");
        props.setProperty("jcifs.smb.client.dfs.disabled", config.bool("dfs", false) ? "false" : "true");
        props.setProperty("jcifs.smb.client.responseTimeout", String.valueOf(config.intVal("timeoutMs", 15_000)));
        props.setProperty("jcifs.smb.client.soTimeout", String.valueOf(config.intVal("idleTimeoutMs", 60_000)));
        props.setProperty("jcifs.smb.client.ipcSigningEnforced", "false");
        props.setProperty("jcifs.smb.client.signingPreferred", "true");

        try {
            this.context = new BaseContext(new PropertyConfiguration(props))
                    .withCredentials(new NtlmPasswordAuthenticator(config.str("domain", ""),
                            config.str("username"), config.str("password")));
            this.root = new SmbFile(rootUrl, this.context);
        } catch (IOException e) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "SMB 初始化失败：" + e.getMessage());
        }
    }

    @Override
    public String protocol() {
        return "smb";
    }

    @Override
    public StorageCapabilities capabilities() {
        return new StorageCapabilities(!readOnly, !readOnly, !readOnly, true, true, true, false, 4096, 4);
    }

    @Override
    public ConnectionTestResult test() {
        long start = System.nanoTime();
        try {
            if (!root.exists()) {
                return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                        StorageErrorCode.NOT_FOUND.name(), "共享或根路径不存在");
            }
            root.listFiles();
            return ConnectionTestResult.ok((System.nanoTime() - start) / 1_000_000);
        } catch (IOException e) {
            StorageException mapped = map(e);
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    mapped.storageCode().name(), mapped.protocolDetail());
        }
    }

    @Override
    public List<StorageEntry> list(String path, ListOptions options) {
        String relative = RemotePath.normalize(path);
        ListOptions opt = (options == null ? ListOptions.firstPage() : options).normalize();
        try {
            SmbFile dir = dir(relative);
            if (!dir.exists() || !dir.isDirectory()) {
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "目录不存在：" + relative);
            }
            SmbFile[] files = dir.listFiles();
            List<StorageEntry> entries = new java.util.ArrayList<>();
            for (SmbFile file : files) {
                String name = file.getName();
                if (name.endsWith("/")) {
                    name = name.substring(0, name.length() - 1);
                }
                if (!opt.includeHidden() && (name.startsWith(".") || name.startsWith("~"))) {
                    continue;
                }
                String entryPath = relative.isEmpty() ? name : relative + "/" + name;
                entries.add(toEntry(file, entryPath, name));
            }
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
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public StorageEntry stat(String path) {
        String relative = RemotePath.normalize(path);
        try {
            SmbFile file = file(relative);
            if (!file.exists()) {
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "路径不存在：" + relative);
            }
            String name = RemotePath.name(relative);
            return toEntry(file, relative, name.isEmpty() ? "/" : name);
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public InputStream openRead(String path, ByteRange range) {
        String relative = RemotePath.normalize(path);
        try {
            SmbFile file = file(relative);
            if (!file.exists() || file.isDirectory()) {
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "文件不存在：" + relative);
            }
            SmbRandomAccessFile raf = new SmbRandomAccessFile(file, "r");
            long length = file.length();
            long start = 0;
            long count = length;
            if (range != null) {
                if (range.startInclusive() >= length) {
                    raf.close();
                    throw new StorageException(StorageErrorCode.IO_ERROR, false, "Range 越界");
                }
                start = range.startInclusive();
                count = Math.min(range.length(), length - start);
                raf.seek(start);
            }
            InputStream raw = new InputStream() {
                @Override
                public int read() throws IOException {
                    return raf.read();
                }

                @Override
                public int read(byte[] buffer, int offset, int len) throws IOException {
                    return raf.read(buffer, offset, len);
                }

                @Override
                public void close() throws IOException {
                    raf.close();
                }
            };
            return BoundedInputStream.of(raw, count);
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public OutputStream openWrite(String path, WriteMode mode) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String relative = RemotePath.normalize(path);
        try {
            SmbFile file = file(relative);
            if (mode == WriteMode.CREATE && file.exists()) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目标已存在：" + relative);
            }
            return new SmbFileOutputStream(file, mode == WriteMode.APPEND);
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public void delete(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String relative = RemotePath.normalize(path);
        try {
            SmbFile file = file(relative);
            if (!file.exists()) {
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "路径不存在：" + relative);
            }
            file.delete();
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public void mkdir(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        try {
            SmbFile dir = dir(RemotePath.normalize(path));
            if (dir.exists()) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目录已存在");
            }
            dir.mkdir();
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public void move(String from, String to) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        try {
            SmbFile source = file(RemotePath.normalize(from));
            SmbFile target = file(RemotePath.normalize(to));
            if (!source.exists()) {
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "源文件不存在");
            }
            if (target.exists()) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目标已存在");
            }
            source.renameTo(target);
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public String describe(String path) {
        String relative = RemotePath.normalize(path);
        return shareUrl + (basePath.isEmpty() ? "" : basePath + "/") + relative;
    }

    @Override
    public void close() {
        try {
            context.close();
        } catch (Exception ignored) {
        }
    }

    private SmbFile dir(String relative) throws IOException {
        return relative.isEmpty() ? root : new SmbFile(root, relative + "/");
    }

    private SmbFile file(String relative) throws IOException {
        return relative.isEmpty() ? root : new SmbFile(root, relative);
    }

    private StorageEntry toEntry(SmbFile file, String path, String name) throws IOException {
        boolean directory = file.isDirectory();
        return new StorageEntry(path, name, directory, directory ? 0 : file.length(),
                java.time.Instant.ofEpochMilli(file.getLastModified()),
                directory ? null : file.length() + "-" + file.getLastModified(), null);
    }

    private StorageException map(IOException e) {
        if (e instanceof SmbException smb) {
            int status = smb.getNtStatus();
            if (status == STATUS_LOGON_FAILURE || status == STATUS_ACCOUNT_RESTRICTION) {
                return new StorageException(StorageErrorCode.AUTH_FAILED, false, "SMB 认证失败：" + smb.getMessage());
            }
            if (status == STATUS_ACCESS_DENIED) {
                return new StorageException(StorageErrorCode.PERMISSION_DENIED, false, "SMB 权限不足：" + smb.getMessage());
            }
            if (status == STATUS_OBJECT_NAME_NOT_FOUND || status == STATUS_OBJECT_PATH_NOT_FOUND
                    || status == STATUS_BAD_NETWORK_NAME) {
                return new StorageException(StorageErrorCode.NOT_FOUND, false, "SMB 路径不存在：" + smb.getMessage());
            }
            if (status == STATUS_OBJECT_NAME_COLLISION) {
                return new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "SMB 目标已存在");
            }
            return new StorageException(StorageErrorCode.IO_ERROR, true, "SMB 错误 " + Integer.toHexString(status)
                    + "：" + smb.getMessage());
        }
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        if (message.toLowerCase(java.util.Locale.ROOT).contains("timeout")
                || message.contains("UnknownHost") || message.contains("Connection refused")) {
            return new StorageException(StorageErrorCode.CONNECT_TIMEOUT, true, "SMB 连接失败：" + message);
        }
        return new StorageException(StorageErrorCode.IO_ERROR, true, "SMB IO 失败：" + message);
    }
}