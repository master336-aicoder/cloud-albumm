package com.cloudalbum.storage.adapter.ftp;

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
import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.apache.commons.net.ftp.FTPReply;
import org.apache.commons.net.ftp.FTPSClient;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * FTP / FTPS 适配器（commons-net）：被动模式、UTF-8、Range 续传、MLSD 优先。
 */
public class FtpStorageAdapter implements StorageAdapter {

    private final AdapterConfig config;
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final String basePath;
    private final String tlsMode;
    private final boolean passive;
    private final boolean readOnly;
    private final int timeoutMs;
    private final String encoding;

    private FTPClient client;

    public FtpStorageAdapter(String rootPath, AdapterConfig config, boolean readOnly) {
        this.config = config;
        this.readOnly = readOnly;
        this.host = config.required("host");
        this.tlsMode = config.str("tls", "none").toLowerCase(Locale.ROOT);
        this.port = config.intVal("port", "implicit".equals(tlsMode) ? 990 : 21);
        this.username = config.str("username", "anonymous");
        this.password = config.str("password", "");
        this.basePath = RemotePath.normalize(rootPath);
        this.passive = config.bool("passive", true);
        this.timeoutMs = config.intVal("timeoutMs", 15_000);
        this.encoding = config.str("encoding", "UTF-8");
    }

    @Override
    public String protocol() {
        return "ftp";
    }

    @Override
    public StorageCapabilities capabilities() {
        return new StorageCapabilities(!readOnly, !readOnly, !readOnly, true, true, true, false, 4096, 3);
    }

    @Override
    public ConnectionTestResult test() {
        long start = System.nanoTime();
        try {
            synchronized (this) {
                connect();
                list("", new ListOptions(1, null, false));
            }
            return ConnectionTestResult.ok((System.nanoTime() - start) / 1_000_000);
        } catch (StorageException e) {
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    e.storageCode().name(), e.protocolDetail());
        } catch (IOException e) {
            StorageException mapped = map(e);
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    mapped.storageCode().name(), mapped.protocolDetail());
        }
    }

    @Override
    public List<StorageEntry> list(String path, ListOptions options) {
        ListOptions opt = (options == null ? ListOptions.firstPage() : options).normalize();
        String remote = RemotePath.absolute(basePath, path);
        synchronized (this) {
            try {
                connect();
                FTPFile[] files = listFiles(remote);
                List<StorageEntry> entries = new ArrayList<>();
                for (FTPFile file : files) {
                    String name = file.getName();
                    if (".".equals(name) || "..".equals(name)) {
                        continue;
                    }
                    if (!opt.includeHidden() && isHidden(name)) {
                        continue;
                    }
                    String relative = RemotePath.relative(basePath, path);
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
    }

    @Override
    public StorageEntry stat(String path) {
        String remote = RemotePath.absolute(basePath, path);
        synchronized (this) {
            try {
                connect();
                if (remote.equals("/") || remote.isEmpty()) {
                    return new StorageEntry("", "/", true, 0, null, null, null);
                }
                FTPFile file = statFile(remote);
                if (file == null) {
                    throw new StorageException(StorageErrorCode.NOT_FOUND, false, "路径不存在：" + remote);
                }
                return toEntry(file, RemotePath.normalize(path), file.getName());
            } catch (IOException e) {
                throw map(e);
            }
        }
    }

    @Override
    public InputStream openRead(String path, ByteRange range) {
        String remote = RemotePath.absolute(basePath, path);
        synchronized (this) {
            try {
                connect();
                long start = 0;
                long length = -1;
                if (range != null) {
                    start = range.startInclusive();
                    client.setRestartOffset(start);
                    length = range.length();
                }
                InputStream in = client.retrieveFileStream(remote);
                if (in == null) {
                    throw new StorageException(StorageErrorCode.NOT_FOUND, false,
                            "无法读取文件：" + remote + "（" + client.getReplyString() + "）");
                }
                long count = length >= 0 ? length : Long.MAX_VALUE;
                return new BoundedInputStream(in, count, stream -> completePending(client));
            } catch (IOException e) {
                throw map(e);
            }
        }
    }

    @Override
    public OutputStream openWrite(String path, WriteMode mode) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String remote = RemotePath.absolute(basePath, path);
        synchronized (this) {
            try {
                connect();
                mkdirs(RemotePath.parent(RemotePath.absolute(basePath, path)));
                if (mode == WriteMode.CREATE && statFile(remote) != null) {
                    throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目标已存在：" + remote);
                }
                OutputStream out = mode == WriteMode.APPEND
                        ? client.appendFileStream(remote) : client.storeFileStream(remote);
                if (out == null) {
                    throw new StorageException(StorageErrorCode.IO_ERROR, true,
                            "无法写入文件：" + remote + "（" + client.getReplyString() + "）");
                }
                return new PendingOutputStream(out, () -> completePending(client));
            } catch (IOException e) {
                throw map(e);
            }
        }
    }

    @Override
    public void delete(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String remote = RemotePath.absolute(basePath, path);
        synchronized (this) {
            try {
                connect();
                FTPFile file = statFile(remote);
                boolean ok = file != null && file.isDirectory() ? client.removeDirectory(remote) : client.deleteFile(remote);
                if (!ok) {
                    throw new StorageException(StorageErrorCode.IO_ERROR, true,
                            "删除失败：" + remote + "（" + client.getReplyString() + "）");
                }
            } catch (IOException e) {
                throw map(e);
            }
        }
    }

    @Override
    public void mkdir(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String remote = RemotePath.absolute(basePath, path);
        synchronized (this) {
            try {
                connect();
                if (!client.makeDirectory(remote)) {
                    throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false,
                            "创建目录失败：" + client.getReplyString());
                }
            } catch (IOException e) {
                throw map(e);
            }
        }
    }

    @Override
    public void move(String from, String to) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String source = RemotePath.absolute(basePath, from);
        String target = RemotePath.absolute(basePath, to);
        synchronized (this) {
            try {
                connect();
                if (statFile(source) == null) {
                    throw new StorageException(StorageErrorCode.NOT_FOUND, false, "源路径不存在：" + source);
                }
                if (!client.rename(source, target)) {
                    throw new StorageException(StorageErrorCode.IO_ERROR, true,
                            "重命名失败：" + client.getReplyString());
                }
            } catch (IOException e) {
                throw map(e);
            }
        }
    }

    @Override
    public String describe(String path) {
        return "ftp://" + host + ":" + port + RemotePath.absolute(basePath, path);
    }

    @Override
    public void close() {
        synchronized (this) {
            if (client != null && client.isConnected()) {
                try {
                    client.logout();
                } catch (IOException ignored) {
                }
                try {
                    client.disconnect();
                } catch (IOException ignored) {
                }
            }
            client = null;
        }
    }

    private void connect() throws IOException {
        if (client != null && client.isConnected()) {
            return;
        }
        FTPClient candidate;
        if ("implicit".equals(tlsMode) || "explicit".equals(tlsMode)) {
            FTPSClient ftps = config.bool("trustSelfSigned", false)
                    ? new FTPSClient("implicit".equals(tlsMode), trustAllContext())
                    : new FTPSClient("implicit".equals(tlsMode));
            candidate = ftps;
        } else {
            candidate = new FTPClient();
        }
        candidate.setConnectTimeout(timeoutMs);
        candidate.setDefaultTimeout(timeoutMs);
        candidate.setDataTimeout(java.time.Duration.ofMillis(config.intVal("dataTimeoutMs", 60_000)));
        candidate.setControlEncoding(encoding);
        candidate.connect(host, port);
        int reply = candidate.getReplyCode();
        if (!FTPReply.isPositiveCompletion(reply)) {
            candidate.disconnect();
            throw new StorageException(StorageErrorCode.CONNECT_TIMEOUT, true, "FTP 连接被拒绝：" + reply);
        }
        if (!candidate.login(username, password)) {
            int loginReply = candidate.getReplyCode();
            candidate.disconnect();
            throw new StorageException(loginReply == 530 ? StorageErrorCode.AUTH_FAILED : StorageErrorCode.IO_ERROR,
                    false, "FTP 登录失败：" + loginReply);
        }
        candidate.setFileType(FTP.BINARY_FILE_TYPE);
        if (passive) {
            candidate.enterLocalPassiveMode();
        } else {
            candidate.enterLocalActiveMode();
        }
        if (candidate instanceof FTPSClient ftps) {
            ftps.execPBSZ(0);
            ftps.execPROT("P");
        }
        client = candidate;
    }

    private FTPFile[] listFiles(String remote) throws IOException {
        try {
            FTPFile[] files = client.mlistDir(remote);
            if (files != null) {
                return files;
            }
        } catch (IOException ignored) {
            // 部分服务器不支持 MLSD，回退 LIST
        }
        FTPFile[] files = client.listFiles(remote);
        return files == null ? new FTPFile[0] : files;
    }

    private FTPFile statFile(String remote) throws IOException {
        try {
            FTPFile file = client.mlistFile(remote);
            if (file != null) {
                return file;
            }
        } catch (IOException ignored) {
        }
        String parent = RemotePath.parent(remote);
        String name = RemotePath.name(remote);
        for (FTPFile file : listFiles(parent.isEmpty() ? "/" : parent)) {
            if (file.getName().equals(name)) {
                return file;
            }
        }
        return null;
    }

    private void mkdirs(String directory) throws IOException {
        if (directory.isEmpty() || "/".equals(directory) || ".".equals(directory)) {
            return;
        }
        String current = "";
        for (String segment : directory.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            current = current + "/" + segment;
            if (!client.changeWorkingDirectory(current)) {
                client.makeDirectory(current);
            }
        }
        client.changeWorkingDirectory("/");
    }

    private StorageEntry toEntry(FTPFile file, String path, String name) {
        Instant modified = file.getTimestampInstant();
        boolean directory = file.isDirectory();
        return new StorageEntry(path, name, directory, directory ? 0 : file.getSize(), modified,
                directory ? null : file.getSize() + "-" + (modified == null ? 0 : modified.toEpochMilli()), null);
    }

    private boolean isHidden(String name) {
        return name.startsWith(".") || name.startsWith("~");
    }

    private StorageException map(IOException e) {
        int reply = client == null ? 0 : client.getReplyCode();
        if (reply == 530) {
            return new StorageException(StorageErrorCode.AUTH_FAILED, false, "FTP 认证失败：" + e.getMessage());
        }
        if (reply == 550) {
            return new StorageException(StorageErrorCode.NOT_FOUND, false, "FTP 路径不存在：" + e.getMessage());
        }
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        if (e instanceof org.apache.commons.net.ftp.FTPConnectionClosedException
                || message.toLowerCase(Locale.ROOT).contains("timeout")
                || message.toLowerCase(Locale.ROOT).contains("connection")) {
            return new StorageException(StorageErrorCode.CONNECT_TIMEOUT, true, "FTP 连接异常：" + message);
        }
        return new StorageException(StorageErrorCode.IO_ERROR, true, "FTP 操作失败：" + message);
    }

    private void completePending(FTPClient target) {
        try {
            target.completePendingCommand();
        } catch (IOException ignored) {
        }
    }

    private static SSLContext trustAllContext() {
        try {
            TrustManager[] managers = new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers, new java.security.SecureRandom());
            return context;
        } catch (Exception e) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "FTPS TLS 初始化失败");
        }
    }

    /** 写入流关闭后完成 FTP 数据连接命令。 */
    private static final class PendingOutputStream extends java.io.FilterOutputStream {
        private final Runnable afterClose;

        private PendingOutputStream(OutputStream out, Runnable afterClose) {
            super(out);
            this.afterClose = afterClose;
        }

        @Override
        public void close() throws IOException {
            IOException failure = null;
            try {
                super.close();
            } catch (IOException e) {
                failure = e;
            }
            afterClose.run();
            if (failure != null) {
                throw failure;
            }
        }
    }
}