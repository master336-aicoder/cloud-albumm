package com.cloudalbum.storage.adapter.webdav;

import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.storage.adapter.support.AdapterConfig;
import com.cloudalbum.storage.spi.ConnectionTestResult;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageEntry;
import com.cloudalbum.storage.spi.WriteMode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WebDAV 适配器对模拟 DAV 服务端的协议级验证：PROPFIND、Range、PUT、MOVE、DELETE。
 */
class WebDavStorageAdapterTest {

    private HttpServer server;
    private WebDavStorageAdapter adapter;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final Map<String, String> moves = new ConcurrentHashMap<>();
    private final Map<String, String> puts = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() throws IOException {
        objects.put("/dav/photos/a.jpg", "0123456789".getBytes(StandardCharsets.UTF_8));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/dav", this::handle);
        server.start();
        int port = server.getAddress().getPort();
        adapter = new WebDavStorageAdapter("photos", AdapterConfig.of(Map.of(
                "url", "http://127.0.0.1:" + port + "/dav",
                "authType", "none",
                "allowLoopback", "true",
                "timeoutMs", "5000")), false);
    }

    @AfterEach
    void tearDown() {
        adapter.close();
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void testReportsOnline() {
        ConnectionTestResult result = adapter.test();
        assertTrue(result.ok(), result.message());
    }

    @Test
    void listParsesMultistatus() {
        List<StorageEntry> entries = adapter.list("", ListOptions.firstPage());
        assertEquals(2, entries.size());
        StorageEntry dir = entries.stream().filter(e -> "2024".equals(e.name())).findFirst().orElse(null);
        StorageEntry file = entries.stream().filter(e -> "a.jpg".equals(e.name())).findFirst().orElse(null);
        assertNotNull(dir);
        assertTrue(dir.directory());
        assertNotNull(file);
        assertFalse(file.directory());
        assertEquals(10, file.size());
    }

    @Test
    void statReturnsSizeAndEtag() {
        StorageEntry entry = adapter.stat("a.jpg");
        assertEquals("a.jpg", entry.name());
        assertEquals(10, entry.size());
        assertEquals("\"etag-a\"", entry.etag());
    }

    @Test
    void rangeReadReturnsRequestedSlice() throws IOException {
        ByteRange range = ByteRange.parse("bytes=2-5", 10);
        try (InputStream in = adapter.openRead("a.jpg", range)) {
            assertEquals("2345", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void openWriteUploadsOnClose() throws IOException {
        try (OutputStream out = adapter.openWrite("b.txt", WriteMode.CREATE)) {
            out.write("hello".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("hello", puts.get("/dav/photos/b.txt"));
    }

    @Test
    void moveIssuesDavMove() {
        adapter.move("a.jpg", "c.jpg");
        assertTrue(moves.get("/dav/photos/a.jpg").endsWith("/dav/photos/c.jpg"));
    }

    @Test
    void deleteIssuesDavDelete() {
        adapter.delete("a.jpg");
        assertFalse(objects.containsKey("/dav/photos/a.jpg"));
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        switch (method) {
            case "PROPFIND" -> {
                String depth = exchange.getRequestHeaders().getFirst("Depth");
                if ("0".equals(depth)) {
                    respond(exchange, 207, multistatus(List.of(entryXml(path,
                            path.equals("/dav/photos") || path.equals("/dav/photos/2024"), false))));
                } else if ("/dav/photos/2024".equals(path)) {
                    respond(exchange, 207, multistatus(List.of(
                            entryXml(path, true, true))));
                } else {
                    respond(exchange, 207, multistatus(List.of(
                            entryXml("/dav/photos", true, true),
                            entryXml("/dav/photos/2024/", true, false),
                            entryXml("/dav/photos/a.jpg", false, false))));
                }
            }
            case "GET" -> {
                byte[] data = objects.get(path);
                if (data == null) {
                    respond(exchange, 404, "");
                    return;
                }
                String range = exchange.getRequestHeaders().getFirst("Range");
                if (range != null && range.startsWith("bytes=")) {
                    String[] parts = range.substring(6).split("-");
                    int start = Integer.parseInt(parts[0]);
                    int end = Math.min(Integer.parseInt(parts[1]), data.length - 1);
                    byte[] slice = new byte[end - start + 1];
                    System.arraycopy(data, start, slice, 0, slice.length);
                    exchange.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + data.length);
                    exchange.sendResponseHeaders(206, slice.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(slice);
                    }
                } else {
                    exchange.sendResponseHeaders(200, data.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(data);
                    }
                }
            }
            case "HEAD" -> {
                if (objects.containsKey(path)) {
                    exchange.getResponseHeaders().add("Content-Length", String.valueOf(objects.get(path).length));
                    exchange.sendResponseHeaders(200, -1);
                } else {
                    exchange.sendResponseHeaders(404, -1);
                }
            }
            case "PUT" -> {
                byte[] body = exchange.getRequestBody().readAllBytes();
                objects.put(path, body);
                puts.put(path, new String(body, StandardCharsets.UTF_8));
                respond(exchange, 201, "");
            }
            case "MOVE" -> {
                String destination = exchange.getRequestHeaders().getFirst("Destination");
                moves.put(path, destination);
                byte[] data = objects.remove(path);
                if (data != null) {
                    objects.put(java.net.URI.create(destination).getPath(), data);
                }
                respond(exchange, 201, "");
            }
            case "DELETE" -> {
                objects.remove(path);
                respond(exchange, 204, "");
            }
            default -> respond(exchange, 405, "");
        }
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
        exchange.close();
    }

    private String multistatus(List<String> entries) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><D:multistatus xmlns:D=\"DAV:\">"
                + String.join("", entries) + "</D:multistatus>";
    }

    private String entryXml(String href, boolean collection, boolean self) {
        String modified = DateTimeFormatter.RFC_1123_DATE_TIME
                .format(ZonedDateTime.now(ZoneOffset.UTC));
        return "<D:response><D:href>" + href + "</D:href><D:propstat><D:prop>"
                + "<D:displayname>" + (self ? "photos" : href.substring(href.lastIndexOf('/', href.length() - 2) + 1).replace("/", ""))
                + "</D:displayname>"
                + "<D:resourcetype>" + (collection ? "<D:collection/>" : "") + "</D:resourcetype>"
                + "<D:getcontentlength>" + (collection ? 0 : 10) + "</D:getcontentlength>"
                + "<D:getlastmodified>" + modified + "</D:getlastmodified>"
                + "<D:getetag>\"etag-a\"</D:getetag>"
                + "</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>";
    }
}