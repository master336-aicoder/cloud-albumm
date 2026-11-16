package com.cloudalbum.storage.adapter.webdav;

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
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.classic.methods.HttpDelete;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpHead;
import org.apache.hc.client5.http.classic.methods.HttpPut;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.SSLConnectionSocketFactoryBuilder;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.InputStreamEntity;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * WebDAV 适配器（RFC 4918）：PROPFIND、Range、PUT/MKCOL/MOVE/DELETE。
 * 基于 Apache HttpClient 5，支持 Basic / Digest / Bearer 认证与自签证书信任。
 */
public class WebDavStorageAdapter implements StorageAdapter {

    private static final String PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:"><d:prop><d:displayname/><d:resourcetype/>
            <d:getcontentlength/><d:getlastmodified/><d:getetag/></d:prop></d:propfind>
            """;

    private final AdapterConfig config;
    private final String baseUrl;
    private final String basePath;
    private final boolean readOnly;
    private final String authType;
    private final String bearerToken;
    private final String username;
    private final String password;
    private final int timeoutMs;
    private final CloseableHttpClient client;

    public WebDavStorageAdapter(String rootPath, AdapterConfig config, boolean readOnly) {
        this.config = config;
        this.readOnly = readOnly;
        this.authType = config.str("authType", "basic").toLowerCase(Locale.ROOT);
        this.bearerToken = config.str("token", "");
        this.username = config.str("username", "");
        this.password = config.str("password", "");
        this.timeoutMs = config.intVal("timeoutMs", 30_000);

        String url = config.str("url", "");
        String path = RemotePath.normalize(rootPath);
        if (path.startsWith("http://") || path.startsWith("https://")) {
            url = path;
            path = "";
        }
        if (url == null || url.isBlank()) {
            throw new StorageException(StorageErrorCode.AUTH_FAILED, false, "WebDAV 需要服务地址（url）");
        }
        String trimmed = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        assertSafeUrl(trimmed);
        this.baseUrl = trimmed;
        this.basePath = path;

        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.ofMilliseconds(Math.min(timeoutMs, 10_000)))
                .setResponseTimeout(Timeout.ofMilliseconds(timeoutMs))
                .build();

        var builder = HttpClients.custom().setDefaultRequestConfig(requestConfig);
        if ("basic".equals(authType) || "digest".equals(authType)) {
            BasicCredentialsProvider provider = new BasicCredentialsProvider();
            provider.setCredentials(new AuthScope(null, -1),
                    new UsernamePasswordCredentials(username, password.toCharArray()));
            builder.setDefaultCredentialsProvider(provider);
        }
        if (config.bool("trustSelfSigned", false)) {
            try {
                var sslContext = org.apache.hc.core5.ssl.SSLContextBuilder.create()
                        .loadTrustMaterial((chain, authType) -> true).build();
                var manager = PoolingHttpClientConnectionManagerBuilder.create()
                        .setSSLSocketFactory(SSLConnectionSocketFactoryBuilder.create()
                                .setSslContext(sslContext).build())
                        .build();
                builder.setConnectionManager(manager);
            } catch (Exception e) {
                throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "WebDAV TLS 初始化失败");
            }
        }
        this.client = builder.build();
    }

    @Override
    public String protocol() {
        return "webdav";
    }

    @Override
    public StorageCapabilities capabilities() {
        return new StorageCapabilities(!readOnly, !readOnly, !readOnly, true, true, true, true, 2048, 3);
    }

    @Override
    public ConnectionTestResult test() {
        long start = System.nanoTime();
        try {
            HttpUriRequestBase request = propfind(urlOf("") + "/", 0);
            try (CloseableHttpResponse response = client.execute(request)) {
                int status = response.getCode();
                EntityUtils.consumeQuietly(response.getEntity());
                if (status == 207 || status == 200) {
                    return ConnectionTestResult.ok((System.nanoTime() - start) / 1_000_000);
                }
                return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                        status == 401 ? StorageErrorCode.AUTH_FAILED.name() : StorageErrorCode.IO_ERROR.name(),
                        "WebDAV 返回 HTTP " + status);
            }
        } catch (IOException e) {
            StorageException mapped = map(e);
            return ConnectionTestResult.fail((System.nanoTime() - start) / 1_000_000,
                    mapped.storageCode().name(), mapped.protocolDetail());
        }
    }

    @Override
    public List<StorageEntry> list(String path, ListOptions options) {
        ListOptions opt = (options == null ? ListOptions.firstPage() : options).normalize();
        String relative = RemotePath.normalize(path);
        String url = urlOf(relative);
        try {
            HttpUriRequestBase request = propfind(url + "/", 1);
            try (CloseableHttpResponse response = client.execute(request)) {
                int status = response.getCode();
                if (status == 404) {
                    EntityUtils.consumeQuietly(response.getEntity());
                    throw new StorageException(StorageErrorCode.NOT_FOUND, false, "目录不存在：" + relative);
                }
                if (status != 207) {
                    EntityUtils.consumeQuietly(response.getEntity());
                    throw statusError(status, "列目录失败");
                }
                Document document = parse(response.getEntity());
                String selfPath = normalizeHref(url + "/");
                List<StorageEntry> entries = new ArrayList<>();
                NodeList responses = document.getElementsByTagNameNS("*", "response");
                for (int i = 0; i < responses.getLength(); i++) {
                    Element item = (Element) responses.item(i);
                    String href = text(item, "href");
                    if (href == null) {
                        continue;
                    }
                    String hrefPath = normalizeHref(href);
                    if (selfPath.equals(hrefPath)) {
                        continue;
                    }
                    String name = text(item, "displayname");
                    if (name == null || name.isBlank()) {
                        name = hrefPath.endsWith("/")
                                ? hrefPath.substring(hrefPath.lastIndexOf('/', hrefPath.length() - 2) + 1, hrefPath.length() - 1)
                                : RemotePath.name(hrefPath);
                    }
                    if (!opt.includeHidden() && name.startsWith(".")) {
                        continue;
                    }
                    boolean directory = isCollection(item);
                    long size = parseLong(text(item, "getcontentlength"), 0);
                    Instant modified = parseDate(text(item, "getlastmodified"));
                    String entryPath = relative.isEmpty() ? name : relative + "/" + name;
                    String baseRel = relativePathOf(hrefPath);
                    if (!baseRel.isEmpty()) {
                        entryPath = baseRel;
                    }
                    entries.add(new StorageEntry(entryPath, name, directory, directory ? 0 : size, modified,
                            text(item, "getetag"), null));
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
            }
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public StorageEntry stat(String path) {
        String relative = RemotePath.normalize(path);
        String url = urlOf(relative);
        try {
            HttpUriRequestBase request = propfind(url, 0);
            try (CloseableHttpResponse response = client.execute(request)) {
                int status = response.getCode();
                if (status == 404) {
                    EntityUtils.consumeQuietly(response.getEntity());
                    throw new StorageException(StorageErrorCode.NOT_FOUND, false, "路径不存在：" + relative);
                }
                if (status != 207) {
                    EntityUtils.consumeQuietly(response.getEntity());
                    throw statusError(status, "读取属性失败");
                }
                Document document = parse(response.getEntity());
                NodeList responses = document.getElementsByTagNameNS("*", "response");
                if (responses.getLength() == 0) {
                    throw new StorageException(StorageErrorCode.NOT_FOUND, false, "路径不存在：" + relative);
                }
                Element item = (Element) responses.item(0);
                boolean directory = isCollection(item);
                long size = parseLong(text(item, "getcontentlength"), 0);
                return new StorageEntry(relative, relative.isEmpty() ? "/" : RemotePath.name(relative), directory,
                        directory ? 0 : size, parseDate(text(item, "getlastmodified")), text(item, "getetag"), null);
            }
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public InputStream openRead(String path, ByteRange range) {
        String url = urlOf(RemotePath.normalize(path));
        HttpGet get = new HttpGet(URI.create(url));
        decorate(get);
        if (range != null) {
            get.setHeader("Range", "bytes=" + range.startInclusive() + "-" + range.endInclusive());
        }
        try {
            CloseableHttpResponse response = client.execute(get);
            int status = response.getCode();
            if (status >= 300) {
                EntityUtils.consumeQuietly(response.getEntity());
                response.close();
                throw statusError(status, "读取文件失败");
            }
            HttpEntity entity = response.getEntity();
            if (entity == null) {
                response.close();
                throw new StorageException(StorageErrorCode.IO_ERROR, true, "响应为空");
            }
            long length = range != null ? range.length() : entity.getContentLength();
            return new BoundedInputStream(entity.getContent(), length < 0 ? Long.MAX_VALUE : length, stream -> {
                try {
                    response.close();
                } catch (IOException ignored) {
                }
            });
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
        String url = urlOf(relative);
        try {
            if (mode == WriteMode.CREATE && exists(url)) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目标已存在：" + relative);
            }
            Path temp = Files.createTempFile("cloudalbum-dav-", ".upload");
            temp.toFile().deleteOnExit();
            OutputStream fileOut = Files.newOutputStream(temp);
            return new java.io.FilterOutputStream(fileOut) {
                @Override
                public void close() throws IOException {
                    super.close();
                    try {
                        put(url, temp);
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                }
            };
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public void delete(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String url = urlOf(RemotePath.normalize(path));
        HttpDelete delete = new HttpDelete(URI.create(url));
        decorate(delete);
        try (CloseableHttpResponse response = client.execute(delete)) {
            int status = response.getCode();
            EntityUtils.consumeQuietly(response.getEntity());
            if (status == 404) {
                throw new StorageException(StorageErrorCode.NOT_FOUND, false, "路径不存在");
            }
            if (status >= 300 && status != 204) {
                throw statusError(status, "删除失败");
            }
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public void mkdir(String path) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String url = urlOf(RemotePath.normalize(path));
        HttpUriRequestBase request = new HttpUriRequestBase("MKCOL", URI.create(url + "/"));
        decorate(request);
        try (CloseableHttpResponse response = client.execute(request)) {
            int status = response.getCode();
            EntityUtils.consumeQuietly(response.getEntity());
            if (status == 405) {
                throw new StorageException(StorageErrorCode.ALREADY_EXISTS, false, "目录已存在");
            }
            if (status >= 300) {
                throw statusError(status, "创建目录失败");
            }
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public void move(String from, String to) {
        if (readOnly) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该后端为只读挂载");
        }
        String source = urlOf(RemotePath.normalize(from));
        String target = urlOf(RemotePath.normalize(to));
        try {
            int status = move(source, target, false);
            if (status == 412 || status == 409) {
                deleteTargetQuietly(target);
                status = move(source, target, true);
            }
            if (status >= 300) {
                throw statusError(status, "移动失败");
            }
        } catch (IOException e) {
            throw map(e);
        }
    }

    @Override
    public String describe(String path) {
        return urlOf(RemotePath.normalize(path));
    }

    @Override
    public void close() {
        try {
            client.close();
        } catch (IOException ignored) {
        }
    }

    private int move(String source, String target, boolean overwrite) throws IOException {
        HttpUriRequestBase request = new HttpUriRequestBase("MOVE", URI.create(source));
        decorate(request);
        request.setHeader("Destination", target);
        request.setHeader("Overwrite", overwrite ? "T" : "F");
        try (CloseableHttpResponse response = client.execute(request)) {
            EntityUtils.consumeQuietly(response.getEntity());
            return response.getCode();
        }
    }

    private void deleteTargetQuietly(String target) {
        HttpDelete delete = new HttpDelete(URI.create(target));
        decorate(delete);
        try (CloseableHttpResponse response = client.execute(delete)) {
            EntityUtils.consumeQuietly(response.getEntity());
        } catch (IOException ignored) {
        }
    }

    private void put(String url, Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            HttpPut put = new HttpPut(URI.create(url));
            decorate(put);
            put.setEntity(new InputStreamEntity(in, Files.size(file), ContentType.APPLICATION_OCTET_STREAM));
            try (CloseableHttpResponse response = client.execute(put)) {
                int status = response.getCode();
                EntityUtils.consumeQuietly(response.getEntity());
                if (status >= 300) {
                    throw statusError(status, "上传失败");
                }
            }
        }
    }

    private boolean exists(String url) throws IOException {
        HttpHead head = new HttpHead(URI.create(url));
        decorate(head);
        try (CloseableHttpResponse response = client.execute(head)) {
            EntityUtils.consumeQuietly(response.getEntity());
            return response.getCode() < 300;
        }
    }

    private HttpUriRequestBase propfind(String url, int depth) {
        HttpUriRequestBase request = new HttpUriRequestBase("PROPFIND", URI.create(url));
        decorate(request);
        request.setHeader("Depth", String.valueOf(depth));
        request.setEntity(new StringEntity(PROPFIND_BODY, ContentType.create("application/xml", StandardCharsets.UTF_8)));
        return request;
    }

    private void decorate(HttpUriRequestBase request) {
        request.setHeader("User-Agent", "CloudAlbum/0.1 (WebDAV)");
        if ("bearer".equals(authType) && !bearerToken.isBlank()) {
            request.setHeader("Authorization", "Bearer " + bearerToken);
        } else if ("basic".equals(authType) && !username.isEmpty()) {
            String raw = username + ":" + password;
            request.setHeader("Authorization", "Basic "
                    + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8)));
        }
        // digest 认证由 HttpClient 的认证缓存自动完成
    }

    private String urlOf(String relative) {
        String joint = RemotePath.relative(basePath, relative);
        return baseUrl + (joint.isEmpty() ? "" : "/" + RemotePath.encodePath(joint));
    }

    private Document parse(HttpEntity entity) throws IOException {
        try (InputStream in = entity.getContent()) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(in);
        } catch (Exception e) {
            throw new StorageException(StorageErrorCode.IO_ERROR, true, "WebDAV 响应解析失败：" + e.getMessage());
        }
    }

    private String text(Element parent, String localName) {
        NodeList nodes = parent.getElementsByTagNameNS("*", localName);
        if (nodes.getLength() == 0) {
            return null;
        }
        Node node = nodes.item(0);
        String value = node.getTextContent();
        return value == null ? null : value.trim();
    }

    private boolean isCollection(Element response) {
        NodeList types = response.getElementsByTagNameNS("*", "resourcetype");
        if (types.getLength() == 0) {
            return false;
        }
        Element type = (Element) types.item(0);
        return type.getElementsByTagNameNS("*", "collection").getLength() > 0;
    }

    private long parseLong(String value, long fallback) {
        try {
            return value == null ? fallback : Long.parseLong(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private Instant parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private String normalizeHref(String href) {
        String path;
        try {
            path = URI.create(href).getPath();
        } catch (IllegalArgumentException e) {
            path = href;
        }
        if (path == null) {
            path = href;
        }
        path = URLDecoder.decode(path, StandardCharsets.UTF_8);
        if (!path.endsWith("/")) {
            return path;
        }
        return path.substring(0, path.length() - 1);
    }

    private String relativePathOf(String hrefPath) {
        String base;
        try {
            base = URI.create(baseUrl).getPath();
        } catch (IllegalArgumentException e) {
            base = baseUrl;
        }
        if (base == null) {
            base = "";
        }
        base = URLDecoder.decode(base, StandardCharsets.UTF_8);
        if (!basePath.isEmpty()) {
            base = base + "/" + basePath;
        }
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        String path = hrefPath.startsWith(base) ? hrefPath.substring(base.length()) : hrefPath;
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        return path;
    }

    private StorageException statusError(int status, String action) {
        if (status == 401) {
            return new StorageException(StorageErrorCode.AUTH_FAILED, false, action + "：认证失败（401）");
        }
        if (status == 403) {
            return new StorageException(StorageErrorCode.PERMISSION_DENIED, false, action + "：权限不足（403）");
        }
        if (status == 404) {
            return new StorageException(StorageErrorCode.NOT_FOUND, false, action + "：路径不存在（404）");
        }
        if (status == 507) {
            return new StorageException(StorageErrorCode.QUOTA_EXCEEDED, false, action + "：空间不足（507）");
        }
        return new StorageException(StorageErrorCode.IO_ERROR, status >= 500, action + "：HTTP " + status);
    }

    private StorageException map(IOException e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("timed out") || lower.contains("timeout") || lower.contains("connect")) {
            return new StorageException(StorageErrorCode.CONNECT_TIMEOUT, true, "WebDAV 连接失败：" + message);
        }
        return new StorageException(StorageErrorCode.IO_ERROR, true, "WebDAV 操作失败：" + message);
    }

    /** 基础 SSRF 防护：禁止回环、链路本地与云元数据地址；allowLoopback 仅供本机自建服务显式开启。 */
    private void assertSafeUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new StorageException(StorageErrorCode.PATH_INVALID, false, "WebDAV 地址非法");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new StorageException(StorageErrorCode.PATH_INVALID, false, "WebDAV 仅支持 http/https");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new StorageException(StorageErrorCode.PATH_INVALID, false, "WebDAV 地址缺少主机名");
        }
        try {
            boolean allowLoopback = config.bool("allowLoopback", false);
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if ((address.isLoopbackAddress() && !allowLoopback) || address.isLinkLocalAddress()
                        || address.isAnyLocalAddress() || address.isMulticastAddress()) {
                    throw new StorageException(StorageErrorCode.PATH_INVALID, false,
                            "WebDAV 地址不允许指向回环/链路本地/元数据地址");
                }
            }
        } catch (java.net.UnknownHostException e) {
            throw new StorageException(StorageErrorCode.CONNECT_TIMEOUT, true, "WebDAV 主机无法解析：" + host);
        }
    }
}