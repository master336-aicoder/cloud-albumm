package com.cloudalbum.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * V1.0 功能面端到端覆盖：账户/存储/导入/资产/组织/分享/检索/同步/树/系统/客户端。
 */
@SpringBootTest(properties = "app.demo.seed=false")
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class FeatureApiTest {

    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String adminToken() throws Exception {
        var result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"CloudAlbum@2026\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return root.path("data").path("accessToken").asText();
    }

    private JsonNode json(org.springframework.test.web.servlet.MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    @Order(1)
    void accountStorageIngestAndBrowse() throws Exception {
        String token = adminToken();

        mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").isNumber());

        mockMvc.perform(post("/api/v1/groups").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"测试家庭组\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("测试家庭组"));

        mockMvc.perform(post("/api/v1/acl/grants").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectType\":\"USER\",\"subjectId\":2,\"resourceType\":\"LIBRARY\","
                                + "\"resourceId\":1,\"permission\":\"VIEW\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.permission").value("VIEW"));

        mockMvc.perform(get("/api/v1/users/2/quota").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.usedAssets").isNumber());

        Path root = Path.of("data", "sample-photos");
        Files.createDirectories(root);
        Path file = root.resolve("feature-test.png");
        Files.write(file, PNG);

        var ingest = mockMvc.perform(post("/api/v1/ingest/local").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"libraryId\":1,\"backendId\":1,\"paths\":[\"feature-test.png\"],"
                                + "\"mode\":\"REGISTER_ONLY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accepted").value(1))
                .andReturn();
        assertThat(json(ingest).path("data").path("taskId").asLong()).isPositive();

        var timeline = mockMvc.perform(get("/api/v1/libraries/1/timeline")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode items = json(timeline).path("data").path("items");
        assertThat(items.size()).isGreaterThan(0);
        long assetId = items.get(0).path("id").asLong();

        mockMvc.perform(get("/api/v1/assets/" + assetId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(assetId));

        mockMvc.perform(post("/api/v1/assets:batch").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FAVORITE\",\"assetIds\":[" + assetId + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.succeeded").value(1));

        mockMvc.perform(get("/api/v1/search?q=feature-test")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").isNumber());

        mockMvc.perform(get("/api/v1/system/metrics/summary").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.libraries").isNumber());

        mockMvc.perform(get("/api/v1/audit-logs?page=1&size=5").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());
    }

    @Test
    @Order(2)
    void organizeShareTreeAndSync() throws Exception {
        String token = adminToken();
        var timeline = json(mockMvc.perform(get("/api/v1/libraries/1/timeline")
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn());
        long assetId = timeline.path("data").path("items").get(0).path("id").asLong();

        var album = mockMvc.perform(post("/api/v1/albums").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"功能验收相册\",\"libraryId\":1}"))
                .andExpect(status().isCreated())
                .andReturn();
        long albumId = json(album).path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/albums/" + albumId + "/assets")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetIds\":[" + assetId + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.added").value(1));

        mockMvc.perform(post("/api/v1/tags").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"验收标签\",\"libraryId\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("验收标签"));

        mockMvc.perform(get("/api/v1/tree/library").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());

        mockMvc.perform(get("/api/v1/tree/album").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/tree/path?id=album:" + albumId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        // 子相册重命名必须保持父级，搜索必须覆盖子节点
        var child = mockMvc.perform(post("/api/v1/albums").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"子相册\",\"libraryId\":1,\"parentId\":" + albumId + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        long childId = json(child).path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/tree/move").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"album:" + childId + "\",\"newName\":\"子相册改名\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.node.label").value("子相册改名"))
                .andExpect(jsonPath("$.data.node.parentId").value("album:" + albumId));

        mockMvc.perform(get("/api/v1/tree/search?source=album&q=子相册改名")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matches[0].node.id").value("album:" + childId));

        var share = mockMvc.perform(post("/api/v1/shares").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"ASSETS\",\"assetIds\":[" + assetId + "],\"ttlDays\":7,"
                                + "\"allowDownload\":true,\"allowOriginal\":true}"))
                .andExpect(status().isCreated())
                .andReturn();
        String shareToken = json(share).path("data").path("token").asText();
        assertThat(shareToken).isNotBlank();

        mockMvc.perform(get("/api/v1/s/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("ASSETS"));

        mockMvc.perform(get("/api/v1/s/" + shareToken + "/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(assetId));

        mockMvc.perform(get("/api/v1/s/" + shareToken + "/assets/" + assetId + "/thumb")
                        .param("size", "s"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/sync/push").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"opId\":\"op-1\",\"entityType\":\"ASSET\",\"entityId\":" + assetId
                                + ",\"op\":\"UPSERT\",\"payload\":{\"description\":\"同步描述\"}}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applied").value(1));

        mockMvc.perform(get("/api/v1/sync/changes?since=0&limit=100")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());

        mockMvc.perform(get("/api/v1/duplicates").param("libraryId", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @Order(3)
    void chunkedUploadAndDevicePairing() throws Exception {
        String token = adminToken();
        String unique = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        byte[] uniqueTail = unique.getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[PNG.length + uniqueTail.length];
        System.arraycopy(PNG, 0, payload, 0, PNG.length);
        System.arraycopy(uniqueTail, 0, payload, PNG.length, uniqueTail.length);
        String sha = sha256(payload);

        var created = mockMvc.perform(post("/api/v1/uploads").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"libraryId\":1,\"backendId\":1,\"fileName\":\"chunk-" + unique + ".png\","
                                + "\"sizeBytes\":" + payload.length + ",\"sha256\":\"" + sha + "\","
                                + "\"mime\":\"image/png\",\"targetPath\":\"incoming\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String uploadId = json(created).path("data").path("uploadId").asText();
        int chunks = json(created).path("data").path("chunks").asInt();
        assertThat(chunks).isEqualTo(1);

        mockMvc.perform(put("/api/v1/uploads/" + uploadId + "/chunks/0")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content(payload))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/uploads/" + uploadId + ":resume")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.received[0]").value(0));

        mockMvc.perform(post("/api/v1/uploads/" + uploadId + ":complete")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sha256\":\"" + sha + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.assetId").isNumber());

        var pairing = mockMvc.perform(post("/api/v1/device-pairings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceName\":\"测试桌面\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String code = json(pairing).path("data").path("code").asText();
        assertThat(code).hasSize(8);

        mockMvc.perform(post("/api/v1/client:pair")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"deviceName\":\"测试桌面\",\"platform\":\"windows\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deviceId").isNotEmpty())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        mockMvc.perform(get("/api/v1/client/capabilities").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.protocolVersion").value("1.0"));

        mockMvc.perform(post("/api/v1/ai:analyze").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"libraryId\":1,\"kinds\":[\"FACE\"]}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.taskId").isNumber());
    }

    @Test
    @Order(4)
    void viewerCannotWrite() throws Exception {
        var login = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"family\",\"password\":\"Family@2026\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(login.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("accessToken").asText();

        mockMvc.perform(post("/api/v1/libraries").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"越权库\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/trash:purge").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetIds\":[1]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(5)
    void trashZipPasswordShareAndBackup() throws Exception {
        String token = adminToken();
        var timeline = json(mockMvc.perform(get("/api/v1/libraries/1/timeline")
                .header("Authorization", "Bearer " + token)).andExpect(status().isOk()).andReturn());
        long assetId = timeline.path("data").path("items").get(0).path("id").asLong();

        // ZIP 打包
        mockMvc.perform(get("/api/v1/assets:zip").param("ids", String.valueOf(assetId))
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // 密码分享 + 解锁
        var share = mockMvc.perform(post("/api/v1/shares").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"ASSETS\",\"assetIds\":[" + assetId + "],\"password\":\"1234\","
                                + "\"ttlDays\":3,\"allowDownload\":false,\"allowOriginal\":true}"))
                .andExpect(status().isCreated())
                .andReturn();
        String shareToken = json(share).path("data").path("token").asText();

        mockMvc.perform(get("/api/v1/s/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requiresPassword").value(true));
        mockMvc.perform(get("/api/v1/s/" + shareToken + "/items"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/s/" + shareToken + ":unlock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"bad\"}"))
                .andExpect(status().isUnauthorized());
        var unlock = mockMvc.perform(post("/api/v1/s/" + shareToken + ":unlock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"1234\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String session = json(unlock).path("data").path("shareSession").asText();
        mockMvc.perform(get("/api/v1/s/" + shareToken + "/items").header("X-Share-Session", session))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/s/" + shareToken + "/assets/" + assetId + "/download"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/s/" + shareToken + "/assets/" + assetId + "/download")
                        .header("X-Share-Session", session))
                .andExpect(status().isForbidden());

        // 回收站：软删 -> 列表 -> 恢复
        mockMvc.perform(delete("/api/v1/assets/" + assetId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/trash").param("libraryId", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());
        mockMvc.perform(post("/api/v1/trash:restore").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetIds\":[" + assetId + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.restored").value(1));

        mockMvc.perform(get("/api/v1/assets/missing").param("libraryId", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // 维护任务
        mockMvc.perform(post("/api/v1/libraries/1:maintain").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"REBUILD_THUMBS\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.kind").value("REBUILD_THUMBS"));

        // 互动
        mockMvc.perform(post("/api/v1/assets/" + assetId + "/comments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"验收评论\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("验收评论"));
        mockMvc.perform(put("/api/v1/assets/" + assetId + "/reactions/LIKE")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));

        // 保存搜索
        mockMvc.perform(post("/api/v1/saved-searches").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"京都\",\"query\":{\"city\":\"京都\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("京都"));

        // 备份导出（异步）→ 下载
        var export = mockMvc.perform(post("/api/v1/backup:export").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"includeThumbs\":false}"))
                .andExpect(status().isAccepted())
                .andReturn();
        long taskId = json(export).path("data").path("taskId").asLong();
        boolean ready = false;
        for (int i = 0; i < 20 && !ready; i++) {
            Thread.sleep(500);
            int status = mockMvc.perform(get("/api/v1/backup/" + taskId + "/download")
                            .header("Authorization", "Bearer " + token))
                    .andReturn().getResponse().getStatus();
            ready = status == 200;
        }
        assertThat(ready).as("backup zip should be downloadable").isTrue();
    }

    private String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}