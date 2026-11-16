package com.cloudalbum.storage.adapter.sftp;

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
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.SftpException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Vector;

/**
 * SFTP 适配器（JSch）：密码或私钥认证、Host Key 校验、Range 读取、临时文件续写。
 */
public class SftpStorageAdapter implements StorageAdapter {

    private final AdapterConfig config;
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final String basePath;
    private final boolean readOnly;
    private final int timeoutMs;
    private final boolean strictHostKey;

    private Session session;
    private ChannelSftp channel;
    private Path tempKeyFile;

    public SftpStorageAdapter(String rootPath, AdapterConfig config, boolean readOnly) {
        this.config = config;
        this.readOnly = readOnly;
        this.host = config.required("host");
        this.port = config.intVal("port", 22);
        this.username = config.required("username");
        this.password = config.str("password", "");
        this.basePath = RemotePath.normalize(rootPath);
        this.timeoutMs = config.intVal("timeoutMs", 15_000);
        this.strictHostKey = config.bool("strictHostKeyChecking", true);
    }

    @Override
    public String protocol() {
        return "sftp";
    }

    @Override
    public StorageCapabilities capabilities() {
        return new StorageCapabilities(!readOnly, !readOnly, !readOnly, true, true, true, false, 4096, 4);
    }

    @Override
    public ConnectionTestResult test() {
        long start = System.nanoTime();
        try {
            synchronized (this) {
                connect();
                channel.ls(RemotePath.absolute(basePath, ""));
            }
            return ConnectionTestResult.ok((System.nanoTime() - start) / 1_000_000);
        } catch (StorageException e) {
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    e.storageCode().name(), e.protocolDetail());
        } catch (SftpException e) {
            StorageException mapped = map(e);
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    mapped.storageCode().name(), mapped.protocolDetail());
        }
    }

    @Override
    public List<StorageEntry> list(String path, ListOptions options) {
        ListOptions opt = (options == null ? ListOptions.firstPage() : options).normalize();
        String relative = RemotePath.normalize(path);
        synchronized (this) {
            try {
                connect();
                @SuppressWarnings("unchecked")
                Vector<ChannelSftp.LsEntry> items = channel.ls(RemotePath.absolute(basePath, relative));
                List<StorageEntry> entries = new ArrayList<>();
                for (ChannelSftp.LsEntry item : items) {
                    String name = item.getFilename();
                    if (".".equals(name) || "..".equals(name)) {
                        continue;
                    }
                    if (!opt.includeHidden() && (name.startsWith(".") || name.startsWith("~"))) {
                        continue;
                    }
                    String entryPath = relative.isEmpty() ? name : relative + "/" + name;
                    entries.add(toEntry(item.getAttrs(), entryPath, name));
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
            } catch (SftpException e) {
                throw map(e);
            }
        }
    }

    @Override
    public StorageEntry stat(String path) {
        String relative = RemotePath.normalize(path);
        synchronized (this) {
            try {
                connect();
                if (relative.isEmpty()) {
                    return new StorageEntry("", "/", true, 0, null, null, null);
                }
                SftpATTRS attrs = channel.stat(RemotePath.absolute(basePath, relative));
                return toEntry(attrs, relative, RemotePath.name(relative));
            } catch (SftpException e) {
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
                long start = range == null ? 0 : range.startInclusive();
                InputStream in = channel.get(remote, null, start);
                long count = range == null ? Long.MAX_VALUE : range.length();
                return BoundedInputStream.of(in, count);
            } catch (SftpException e) {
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
                String parent = RemotePath.parent(remote);
                if (!parent.isEmpty() && !"/".equals(parent)) {
                    mkdirs(parent);
                }
                if (mode == WriteMode.CREATE) {
                    try {
                        channel.stat(remote);
                        throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目标已存在：" + remote);
                    } catch (SftpException e) {
                        if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) {
                            throw e;
                        }
                    }
                }
                int overwrite = mode == WriteMode.APPEND ? ChannelSftp.APPEND : ChannelSftp.OVERWRITE;
                return channel.put(remote, overwrite);
            } catch (SftpException e) {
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
                SftpATTRS attrs = channel.stat(remote);
                if (attrs.isDir()) {
                    channel.rmdir(remote);
                } else {
                    channel.rm(remote);
                }
            } catch (SftpException e) {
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
                mkdirs(remote);
            } catch (SftpException e) {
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
                channel.rename(source, target);
            } catch (SftpException e) {
                throw map(e);
            }
        }
    }

    @Override
    public String describe(String path) {
        return "sftp://" + username + "@" + host + ":" + port + RemotePath.absolute(basePath, path);
    }

    @Override
    public void close() {
        synchronized (this) {
            if (channel != null && channel.isConnected()) {
                channel.disconnect();
            }
            if (session != null && session.isConnected()) {
                session.disconnect();
            }
            channel = null;
            session = null;
            if (tempKeyFile != null) {
                try {
                    Files.deleteIfExists(tempKeyFile);
                } catch (IOException ignored) {
                }
                tempKeyFile = null;
            }
        }
    }

    private void connect() {
        if (session != null && session.isConnected() && channel != null && channel.isConnected()) {
            return;
        }
        try {
            JSch jsch = new JSch();
            String knownHosts = config.str("knownHosts");
            if (knownHosts != null && !knownHosts.isBlank()) {
                jsch.setKnownHosts(knownHosts);
            }
            String privateKey = config.str("privateKey");
            if (privateKey != null && !privateKey.isBlank()) {
                String identity = privateKey;
                if (privateKey.contains("BEGIN ") && privateKey.contains("KEY")) {
                    tempKeyFile = Files.createTempFile("cloudalbum-sftp-", ".key");
                    tempKeyFile.toFile().deleteOnExit();
                    Files.writeString(tempKeyFile, privateKey, StandardCharsets.UTF_8);
                    identity = tempKeyFile.toString();
                }
                jsch.addIdentity(identity, config.str("privateKeyPassphrase", ""));
            }
            Session candidate = jsch.getSession(username, host, port);
            if (!password.isEmpty()) {
                candidate.setPassword(password);
            }
            candidate.setConfig("StrictHostKeyChecking", strictHostKey ? "yes" : "no");
            if (!strictHostKey) {
                candidate.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive");
            }
            candidate.setTimeout(timeoutMs);
            candidate.setServerAliveInterval(30_000);
            candidate.connect(timeoutMs);
            ChannelSftp channelCandidate = (ChannelSftp) candidate.openChannel("sftp");
            channelCandidate.connect(timeoutMs);
            session = candidate;
            channel = channelCandidate;
        } catch (JSchException e) {
            close();
            throw map(e);
        } catch (IOException e) {
            close();
            throw new StorageException(StorageErrorCode.IO_ERROR, false, "SFTP 私钥读取失败：" + e.getMessage());
        }
    }

    private void mkdirs(String directory) throws SftpException {
        String current = "";
        for (String segment : directory.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            current = current + "/" + segment;
            try {
                channel.stat(current);
            } catch (SftpException e) {
                if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) {
                    throw e;
                }
                channel.mkdir(current);
            }
        }
    }

    private StorageEntry toEntry(SftpATTRS attrs, String path, String name) {
        Instant modified = Instant.ofEpochSecond(attrs.getMTime());
        boolean directory = attrs.isDir();
        return new StorageEntry(path, name, directory, directory ? 0 : attrs.getSize(), modified,
                directory ? null : attrs.getSize() + "-" + attrs.getMTime(), null);
    }

    private StorageException map(SftpException e) {
        int id = e.id;
        if (id == ChannelSftp.SSH_FX_NO_SUCH_FILE) {
            return new StorageException(StorageErrorCode.NOT_FOUND, false, "SFTP 路径不存在：" + e.getMessage());
        }
        if (id == ChannelSftp.SSH_FX_PERMISSION_DENIED) {
            return new StorageException(StorageErrorCode.PERMISSION_DENIED, false, "SFTP 权限不足：" + e.getMessage());
        }
        return new StorageException(StorageErrorCode.IO_ERROR, true, "SFTP 操作失败：" + e.getMessage());
    }

    private StorageException map(JSchException e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("auth fail") || lower.contains("authentication")) {
            return new StorageException(StorageErrorCode.AUTH_FAILED, false, "SFTP 认证失败：" + message);
        }
        if (lower.contains("host key") || lower.contains("hostkey")) {
            return new StorageException(StorageErrorCode.AUTH_FAILED, false,
                    "SFTP 主机密钥未信任：" + message + "（可配置 knownHosts 或关闭严格校验）");
        }
        if (lower.contains("timeout") || lower.contains("unknownhost") || lower.contains("connection")) {
            return new StorageException(StorageErrorCode.CONNECT_TIMEOUT, true, "SFTP 连接失败：" + message);
        }
        return new StorageException(StorageErrorCode.IO_ERROR, true, "SFTP 连接失败：" + message);
    }
}