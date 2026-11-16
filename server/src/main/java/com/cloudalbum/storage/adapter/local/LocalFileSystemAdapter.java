package com.cloudalbum.storage.adapter.local;

import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.common.util.PathGuard;
import com.cloudalbum.storage.spi.ConnectionTestResult;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageCapabilities;
import com.cloudalbum.storage.spi.StorageEntry;
import com.cloudalbum.storage.spi.StorageErrorCode;
import com.cloudalbum.storage.spi.StorageException;
import com.cloudalbum.storage.spi.WriteMode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.List;

/**
 * 本地文件系统适配器：单层列举、Range 读取、原子读写。
 */
public class LocalFileSystemAdapter implements StorageAdapter {

    private static final java.util.Set<String> IGNORED = java.util.Set.of(
            "Thumbs.db", ".DS_Store", "@eaDir", "#recycle");

    private final Path root;
    private final PathGuard guard;
    private final boolean readOnly;

    public LocalFileSystemAdapter(String rootPath) {
        this(rootPath, false);
    }

    public LocalFileSystemAdapter(String rootPath, boolean readOnly) {
        Path candidate = Path.of(rootPath).toAbsolutePath().normalize();
        if (!Files.isDirectory(candidate)) {
            throw new StorageException(StorageErrorCode.PATH_INVALID, false, "root not found: " + rootPath);
        }
        this.root = candidate;
        this.guard = new PathGuard(candidate);
        this.readOnly = readOnly;
    }

    @Override
    public String protocol() {
        return "local";
    }

    @Override
    public StorageCapabilities capabilities() {
        return new StorageCapabilities(!readOnly, !readOnly, !readOnly, true, false, true, false, 4096, 8);
    }

    @Override
    public ConnectionTestResult test() {
        long start = System.nanoTime();
        try {
            stat("");
            list("", new ListOptions(1, null, false));
            return ConnectionTestResult.ok((System.nanoTime() - start) / 1_000_000);
        } catch (StorageException ex) {
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    ex.storageCode().name(), ex.getMessage());
        }
    }

    @Override
    public List<StorageEntry> list(String path, ListOptions options) {
        Path dir = resolve(path);
        if (!Files.isDirectory(dir)) {
            throw new StorageException(StorageErrorCode.NOT_FOUND, false, "not a directory: " + path);
        }
        ListOptions opt = (options == null ? ListOptions.firstPage() : options).normalize();
        try (var stream = Files.list(dir)) {
            List<Path> all = stream
                    .filter(p -> opt.includeHidden() || !isHidden(p))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                    .toList();
            int start = 0;
            if (opt.afterKey() != null) {
                for (int i = 0; i < all.size(); i++) {
                    if (all.get(i).getFileName().toString().equals(opt.afterKey())) {
                        start = i + 1;
                        break;
                    }
                }
            }
            int end = Math.min(all.size(), start + opt.limit());
            return all.subList(Math.min(start, all.size()), end).stream().map(this::toEntry).toList();
        } catch (IOException e) {
            throw map(e, dir);
        }
    }

    @Override
    public StorageEntry stat(String path) {
        Path file = resolve(path);
        try {
            BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            String etag = attrs.size() + "-" + attrs.lastModifiedTime().toMillis();
            return new StorageEntry(relative(file), file.getFileName().toString(), attrs.isDirectory(),
                    attrs.isDirectory() ? 0 : attrs.size(),
                    attrs.lastModifiedTime().toInstant(), etag,
                    attrs.isDirectory() ? null : probeMime(file));
        } catch (NoSuchFileException e) {
            throw new StorageException(StorageErrorCode.NOT_FOUND, false, "not found: " + path);
        } catch (IOException e) {
            throw map(e, file);
        }
    }

    @Override
    public InputStream openRead(String path, ByteRange range) {
        Path file = resolve(path);
        try {
            RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r");
            long start = 0;
            long remaining = raf.length();
            if (range != null) {
                if (range.startInclusive() >= raf.length()) {
                    raf.close();
                    throw new StorageException(StorageErrorCode.IO_ERROR, false, "range out of bounds");
                }
                start = range.startInclusive();
                remaining = Math.min(range.length(), raf.length() - start);
                raf.seek(start);
            }
            return new BoundedFileInputStream(raf, remaining);
        } catch (IOException e) {
            throw map(e, file);
        }
    }

    @Override
    public OutputStream openWrite(String path, WriteMode mode) {
        requireWritable();
        Path file = resolve(path);
        try {
            if (Files.isDirectory(file)) {
                throw new StorageException(StorageErrorCode.IO_ERROR, false, "is a directory: " + path);
            }
            Files.createDirectories(file.getParent());
            if (mode == WriteMode.CREATE && Files.exists(file)) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "already exists: " + path);
            }
            StandardOpenOption[] options = switch (mode) {
                case CREATE -> new StandardOpenOption[]{StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE};
                case OVERWRITE -> new StandardOpenOption[]{StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE};
                case APPEND -> new StandardOpenOption[]{StandardOpenOption.CREATE, StandardOpenOption.APPEND};
            };
            return Files.newOutputStream(file, options);
        } catch (IOException e) {
            throw map(e, file);
        }
    }

    @Override
    public void delete(String path) {
        requireWritable();
        Path file = resolve(path);
        try {
            Files.delete(file);
        } catch (NoSuchFileException e) {
            throw new StorageException(StorageErrorCode.NOT_FOUND, false, "not found: " + path);
        } catch (IOException e) {
            throw map(e, file);
        }
    }

    @Override
    public void mkdir(String path) {
        requireWritable();
        Path dir = resolve(path);
        try {
            if (Files.exists(dir)) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目录已存在");
            }
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw map(e, dir);
        }
    }

    @Override
    public void move(String from, String to) {
        requireWritable();
        Path source = resolve(from);
        Path target = resolve(to);
        try {
            Files.createDirectories(target.getParent());
            Files.move(source, target);
        } catch (IOException e) {
            throw map(e, source);
        }
    }

    @Override
    public String describe(String path) {
        return "local:" + (path == null || path.isBlank() ? "/" : PathGuard.normalize(path));
    }

    @Override
    public void close() {
        // 无持久连接
    }

    public Path root() {
        return root;
    }

    private Path resolve(String path) {
        try {
            return guard.resolve(path);
        } catch (IllegalArgumentException e) {
            throw new StorageException(StorageErrorCode.PATH_INVALID, false, e.getMessage());
        }
    }

    private void requireWritable() {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
    }

    private String relative(Path file) {
        if (file.equals(root)) {
            return "";
        }
        return root.relativize(file).toString().replace('\\', '/');
    }

    private boolean isHidden(Path path) {
        String name = path.getFileName().toString();
        return name.startsWith(".") || IGNORED.contains(name);
    }

    private StorageEntry toEntry(Path path) {
        try {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
            String etag = attrs.size() + "-" + attrs.lastModifiedTime().toMillis();
            return new StorageEntry(relative(path), path.getFileName().toString(), attrs.isDirectory(),
                    attrs.isDirectory() ? 0 : attrs.size(),
                    attrs.lastModifiedTime().toInstant(), etag,
                    attrs.isDirectory() ? null : probeMime(path));
        } catch (IOException e) {
            throw map(e, path);
        }
    }

    private String probeMime(Path file) {
        try {
            return Files.probeContentType(file);
        } catch (IOException e) {
            return null;
        }
    }

    private StorageException map(IOException e, Path path) {
        if (e instanceof NoSuchFileException) {
            return new StorageException(StorageErrorCode.NOT_FOUND, false, path.toString());
        }
        if (e instanceof AccessDeniedException) {
            return new StorageException(StorageErrorCode.PERMISSION_DENIED, false, path.toString());
        }
        return new StorageException(StorageErrorCode.IO_ERROR, true, path + ": " + e.getMessage());
    }

    private static final class BoundedFileInputStream extends InputStream {
        private final RandomAccessFile file;
        private long remaining;

        private BoundedFileInputStream(RandomAccessFile file, long remaining) {
            this.file = file;
            this.remaining = remaining;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int value = file.read();
            if (value >= 0) {
                remaining--;
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int read = file.read(buffer, offset, (int) Math.min(length, remaining));
            if (read > 0) {
                remaining -= read;
            }
            return read;
        }

        @Override
        public void close() throws IOException {
            file.close();
        }
    }
}