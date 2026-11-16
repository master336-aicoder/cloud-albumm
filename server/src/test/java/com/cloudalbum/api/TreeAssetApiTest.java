package com.cloudalbum.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import com.cloudalbum.library.repository.AssetRepository;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 补齐功能案例：资产列表筛选、批量操作、树目录生命周期、存储配置校验与不可达降级。
 */
@SpringBootTest(properties = {"app.demo.seed=false", "app.ai.face.model-dir=target/no-face-models"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TreeAssetApiTest {

    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AssetRepository assetRepository;

    @Autowired
    private com.cloudalbum.organize.repository.PersonRepository personRepository;

    @Autowired
    private com.cloudalbum.organize.repository.FaceRepository faceRepository;

    @Autowired
    private com.cloudalbum.organize.repository.PersonAssetRepository personAssetRepository;

    @Autowired
    private com.cloudalbum.organize.service.PersonService personService;

    private String token;
    private Path tempDir;
    private Long backendId;
    private Long libraryId;
    private Long assetId;
    private Long tagId;

    private String auth() {
        return "Bearer " + token;
    }

    private JsonNode json(org.springframework.test.web.servlet.MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String adminToken() throws Exception {
        var result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"CloudAlbum@2026\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return json(result).path("data").path("accessToken").asText();
    }

    @Test
    @Order(1)
    void setupLocalLibraryAndScan() throws Exception {
        token = adminToken();
        Path base = Path.of("target").toAbsolutePath();
        Files.createDirectories(base);
        tempDir = Files.createTempDirectory(base, "e2e-tree-");
        Files.createDirectories(tempDir.resolve("2026"));
        Files.write(tempDir.resolve("2026/demo.png"), PNG);

        var backend = mockMvc.perform(post("/api/v1/storage/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"E2E 本地\",\"protocol\":\"local\",\"rootPath\":\""
                                + tempDir.toString().replace("\\", "\\\\") + "\",\"readOnly\":false}"))
                .andExpect(status().isCreated())
                .andReturn();
        backendId = json(backend).path("data").path("id").asLong();

        var library = mockMvc.perform(post("/api/v1/libraries").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"E2E 库\",\"backendIds\":[" + backendId + "]}"))
                .andExpect(status().isCreated())
                .andReturn();
        libraryId = json(library).path("data").path("id").asLong();

        var scan = mockMvc.perform(post("/api/v1/libraries/" + libraryId + ":scan").header("Authorization", auth()))
                .andExpect(status().isAccepted())
                .andReturn();
        long taskId = json(scan).path("data").path("taskId").asLong();
        waitScan(taskId);
    }

    @Test
    @Order(2)
    void assetListSupportsLibraryAndPathFilters() throws Exception {
        var byLibrary = mockMvc.perform(get("/api/v1/assets?libraryId=" + libraryId + "&size=10")
                        .header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andReturn();
        JsonNode items = json(byLibrary).path("data").path("items");
        assertThat(items.size()).isGreaterThan(0);
        assetId = items.get(0).path("id").asLong();

        String storageKey = assetRepository.findById(assetId).orElseThrow().getStorageKey();
        String dir = storageKey.contains("/") ? storageKey.substring(0, storageKey.indexOf("/")) : storageKey;
        mockMvc.perform(get("/api/v1/assets?libraryId=" + libraryId + "&path=" + dir + "&size=10")
                        .header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    @Order(3)
    void batchFavoriteAndTag() throws Exception {
        mockMvc.perform(post("/api/v1/assets:batch").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FAVORITE\",\"assetIds\":[" + assetId + "]}"))
                .andExpect(status().isOk());

        var tag = mockMvc.perform(post("/api/v1/tags").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"E2E 标签\",\"libraryId\":" + libraryId + "}"))
                .andExpect(status().isCreated())
                .andReturn();
        tagId = json(tag).path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/assets:batch").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ADD_TAG\",\"assetIds\":[" + assetId + "],\"tagIds\":[" + tagId + "]}"))
                .andExpect(status().isOk());
    }

    @Test
    @Order(4)
    void treeDirectoryLifecycle() throws Exception {
        String parent = "dir:" + backendId + ":/";
        var created = mockMvc.perform(post("/api/v1/tree/mkdir").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"parentId\":\"" + parent + "\",\"name\":\"e2e-dir\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("dir:" + backendId + ":e2e-dir"))
                .andReturn();
        String dirId = json(created).path("data").path("id").asText();

        mockMvc.perform(get("/api/v1/tree/dir?parent=" + parent).header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.label == 'e2e-dir')]").exists());

        var copied = mockMvc.perform(post("/api/v1/tree/copy").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"" + dirId + "\",\"targetId\":\"" + parent + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.label").value("e2e-dir-副本"))
                .andReturn();
        String copyId = json(copied).path("data").path("id").asText();

        mockMvc.perform(post("/api/v1/tree/delete").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + dirId + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/tree/delete").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + copyId + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/tree/dir?parent=" + parent).header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.label == 'e2e-dir')]").doesNotExist());
    }

    @Test
    @Order(5)
    void storageConfigValidationRejectsMissingFields() throws Exception {
        mockMvc.perform(post("/api/v1/storage/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"缺 url\",\"protocol\":\"webdav\",\"rootPath\":\"/\",\"config\":{\"authType\":\"basic\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CA-COM-002"));

        mockMvc.perform(post("/api/v1/storage/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"缺 share\",\"protocol\":\"smb\",\"rootPath\":\"x\",\"config\":{\"host\":\"127.0.0.1\"}}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/storage/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"缺 bucket\",\"protocol\":\"s3\",\"rootPath\":\"x\",\"config\":{\"endpoint\":\"http://127.0.0.1:1\"}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Order(6)
    void unreachableProtocolDegradesToOffline() throws Exception {
        var created = mockMvc.perform(post("/api/v1/storage/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"不可达 SMB\",\"protocol\":\"smb\",\"rootPath\":\"photo\"," +
                                "\"config\":{\"host\":\"127.0.0.1\",\"port\":\"1\",\"share\":\"photo\",\"timeoutMs\":\"1000\"}}"))
                .andExpect(status().isCreated())
                .andReturn();
        long id = json(created).path("data").path("id").asLong();
        assertThat(json(created).path("data").path("status").asText()).isEqualTo("OFFLINE");
        assertThat(json(created).path("data").path("lastError").asText()).isNotBlank();
        mockMvc.perform(delete("/api/v1/storage/backends/" + id).header("Authorization", auth()))
                .andExpect(status().isOk());
    }

    @Test
    @Order(7)
    void libraryExposesMountPathAndScanIdempotencyKeepsStateConsistent() throws Exception {
        mockMvc.perform(get("/api/v1/libraries/" + libraryId).header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.backends[0].backendId").value(backendId))
                .andExpect(jsonPath("$.data.backends[0].protocol").value("local"))
                .andExpect(jsonPath("$.data.backends[0].rootPath").value(tempDir.toString()));

        var first = mockMvc.perform(post("/api/v1/libraries/" + libraryId + ":scan")
                        .header("Authorization", auth()))
                .andExpect(status().isAccepted())
                .andReturn();
        waitScan(json(first).path("data").path("taskId").asLong());

        // 同一小时默认幂等键：命中已结束任务，库状态必须与任务终态一致（IDLE），不能停留在 SCANNING
        var again = mockMvc.perform(post("/api/v1/libraries/" + libraryId + ":scan")
                        .header("Authorization", auth()))
                .andExpect(status().isAccepted())
                .andReturn();
        assertThat(json(again).path("data").path("status").asText()).isEqualTo("SUCCEEDED");

        mockMvc.perform(get("/api/v1/libraries/" + libraryId).header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scanState").value("IDLE"));
    }

    @Test
    @Order(8)
    void duplicateResolveMovesCopiesToTrash() throws Exception {
        var keeper = new com.cloudalbum.library.domain.Asset();
        keeper.setLibraryId(libraryId);
        keeper.setBackendId(backendId);
        keeper.setStorageKey("dup/keeper.png");
        keeper.setFileName("keeper.png");
        keeper.setMime("image/png");
        keeper.setSizeBytes(100);
        keeper.setContentHash("dup-hash-e2e");
        keeper.setPhash(0L);
        keeper.setStatus(com.cloudalbum.library.domain.AssetStatus.ACTIVE);
        keeper.setPrimary(true);
        keeper = assetRepository.save(keeper);

        var copy = new com.cloudalbum.library.domain.Asset();
        copy.setLibraryId(libraryId);
        copy.setBackendId(backendId);
        copy.setStorageKey("dup/copy.png");
        copy.setFileName("copy.png");
        copy.setMime("image/png");
        copy.setSizeBytes(100);
        copy.setContentHash("dup-hash-e2e");
        copy.setPhash(0L);
        copy.setStatus(com.cloudalbum.library.domain.AssetStatus.ACTIVE);
        copy.setPrimary(false);
        copy = assetRepository.save(copy);

        var groups = mockMvc.perform(get("/api/v1/duplicates?libraryId=" + libraryId)
                        .header("Authorization", auth()))
                .andExpect(status().isOk())
                .andReturn();
        boolean found = false;
        for (JsonNode group : json(groups).path("data")) {
            if (group.path("keeper").path("id").asLong() == keeper.getId()) {
                found = group.path("copies").size() == 1
                        && group.path("copies").get(0).path("id").asLong() == copy.getId()
                        && "IDENTICAL".equals(group.path("reason").asText());
            }
        }
        assertThat(found).isTrue();

        mockMvc.perform(post("/api/v1/duplicates:resolve")
                        .header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetIds\":[" + copy.getId() + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(1))
                .andExpect(jsonPath("$.data.skipped").value(0))
                .andExpect(jsonPath("$.data.reclaimBytes").value(100));
        assertThat(assetRepository.findById(copy.getId()).orElseThrow().getStatus())
                .isEqualTo(com.cloudalbum.library.domain.AssetStatus.DELETED);
        assertThat(assetRepository.findById(keeper.getId()).orElseThrow().getStatus())
                .isEqualTo(com.cloudalbum.library.domain.AssetStatus.ACTIVE);

        // 幂等：重复提交同一副本只计入 skipped，不重复删除
        mockMvc.perform(post("/api/v1/duplicates:resolve")
                        .header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assetIds\":[" + copy.getId() + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(0))
                .andExpect(jsonPath("$.data.skipped").value(1));
    }

    @Test
    @Order(9)
    void mapClustersWorkAndFaceDegradesWithoutModels() throws Exception {
        var gps = new com.cloudalbum.library.domain.Asset();
        gps.setLibraryId(libraryId);
        gps.setBackendId(backendId);
        gps.setStorageKey("geo/beijing.png");
        gps.setFileName("beijing.png");
        gps.setMime("image/png");
        gps.setSizeBytes(200);
        gps.setContentHash("geo-hash-e2e");
        gps.setGpsLat(new java.math.BigDecimal("39.904200"));
        gps.setGpsLon(new java.math.BigDecimal("116.407400"));
        gps.setStatus(com.cloudalbum.library.domain.AssetStatus.ACTIVE);
        assetRepository.save(gps);

        var clusters = mockMvc.perform(get("/api/v1/map/clusters?libraryId=" + libraryId
                        + "&zoom=8&bbox=116,39,117,40").header("Authorization", auth()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode cells = json(clusters).path("data");
        assertThat(cells.size()).isGreaterThan(0);
        assertThat(cells.get(0).path("count").asInt()).isGreaterThan(0);
        String cell = cells.get(0).path("cell").asText();
        assertThat(cell).isNotBlank();

        mockMvc.perform(get("/api/v1/map/assets?libraryId=" + libraryId + "&cell=" + cell)
                        .header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(org.hamcrest.Matchers.greaterThan(0)));

        mockMvc.perform(get("/api/v1/map/packs").header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        mockMvc.perform(get("/api/v1/ai/models").header("Authorization", auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].available").value(false))
                .andExpect(jsonPath("$.data[1].available").value(false));

        mockMvc.perform(post("/api/v1/ai:face-index").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"libraryId\":" + libraryId + "}"))
                .andExpect(status().isConflict());
    }

    /**
     * 回归：人物卡片与详情必须一致。聚类只写 face.person_id 时 person_asset 为空，
     * 导致卡片显示 N 张照片、点进详情却是空列表。
     */
    @Test
    @Order(10)
    void personDetailAssetsDeriveFromFaces() throws Exception {
        var first = savePersonAsset("person/a1.png");
        var second = savePersonAsset("person/a2.png");

        var person = new com.cloudalbum.organize.domain.Person();
        person.setLibraryId(libraryId);
        person.setClusterKey("e2e-person-assets");
        person.setName("E2E 人物");
        person = personRepository.save(person);

        saveFace(person.getId(), first.getId());
        saveFace(person.getId(), second.getId());

        personService.syncLibrary(libraryId);

        assertThat(personAssetRepository.countByPersonId(person.getId())).isEqualTo(2);
        var stored = personRepository.findById(person.getId()).orElseThrow();
        assertThat(stored.getFaceCount()).isEqualTo(2);
        assertThat(stored.getCoverAssetId()).isIn(first.getId(), second.getId());

        var people = mockMvc.perform(get("/api/v1/people?libraryId=" + libraryId).header("Authorization", auth()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode node = null;
        for (JsonNode item : json(people).path("data")) {
            if (item.path("id").asLong() == person.getId()) {
                node = item;
            }
        }
        assertThat(node).isNotNull();
        assertThat(node.path("assetCount").asInt()).isEqualTo(2);
        assertThat(node.path("faceCount").asInt()).isEqualTo(2);
        assertThat(node.path("coverUrl").asText()).isNotBlank();

        var searched = mockMvc.perform(get("/api/v1/search?personId=" + person.getId() + "&size=50")
                        .header("Authorization", auth()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = json(searched).path("data");
        assertThat(data.path("total").asInt()).isGreaterThanOrEqualTo(2);
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        data.path("items").forEach(item -> ids.add(item.path("id").asLong()));
        assertThat(ids).contains(first.getId(), second.getId());
    }

    private com.cloudalbum.library.domain.Asset savePersonAsset(String key) {
        var asset = new com.cloudalbum.library.domain.Asset();
        asset.setLibraryId(libraryId);
        asset.setBackendId(backendId);
        asset.setStorageKey(key);
        asset.setFileName(key.substring(key.lastIndexOf('/') + 1));
        asset.setMime("image/png");
        asset.setSizeBytes(120);
        asset.setContentHash("person-hash-" + key);
        asset.setStatus(com.cloudalbum.library.domain.AssetStatus.ACTIVE);
        return assetRepository.save(asset);
    }

    private void saveFace(Long personId, Long assetId) {
        var face = new com.cloudalbum.organize.domain.Face();
        face.setLibraryId(libraryId);
        face.setAssetId(assetId);
        face.setPersonId(personId);
        face.setBboxX(1);
        face.setBboxY(1);
        face.setBboxW(10);
        face.setBboxH(10);
        face.setScore(new java.math.BigDecimal("0.9000"));
        face.setEmbedding(com.cloudalbum.common.util.FloatVectorCodec.encode(new float[]{1f, 0f, 0f}));
        face.setModelVersion("e2e");
        face.setNeedsReview(false);
        faceRepository.save(face);
    }

    /**
     * 挂载管理保存语义：一次提交目标集合，服务端按差量挂载/卸载，返回最新挂载快照。
     */
    @Test
    @Order(11)
    void setMountsReplacesBackendSet() throws Exception {
        Path extraDir = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "e2e-mount-");
        var extra = mockMvc.perform(post("/api/v1/storage/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"E2E 第二存储\",\"protocol\":\"local\",\"rootPath\":\""
                                + extraDir.toString().replace("\\", "\\\\") + "\",\"readOnly\":false}"))
                .andExpect(status().isCreated())
                .andReturn();
        long extraBackendId = json(extra).path("data").path("id").asLong();

        mockMvc.perform(put("/api/v1/libraries/" + libraryId + "/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"backendIds\":[" + backendId + "," + extraBackendId + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.backends.length()").value(2));

        mockMvc.perform(put("/api/v1/libraries/" + libraryId + "/backends").header("Authorization", auth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"backendIds\":[" + backendId + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.backends.length()").value(1))
                .andExpect(jsonPath("$.data.backends[0].backendId").value(backendId));

        var lib = mockMvc.perform(get("/api/v1/libraries/" + libraryId).header("Authorization", auth()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json(lib).path("data").path("backends").size()).isEqualTo(1);
    }

    @AfterAll
    void cleanup() throws Exception {
        if (libraryId != null) {
            mockMvc.perform(delete("/api/v1/libraries/" + libraryId).header("Authorization", auth()));
        }
        if (backendId != null) {
            mockMvc.perform(delete("/api/v1/storage/backends/" + backendId).header("Authorization", auth()));
        }
        if (tempDir != null && Files.exists(tempDir)) {
            try (var walk = Files.walk(tempDir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                    }
                });
            }
        }
    }

    private void waitScan(long taskId) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            var result = mockMvc.perform(get("/api/v1/tasks?size=50").header("Authorization", auth()))
                    .andExpect(status().isOk()).andReturn();
            for (JsonNode item : json(result).path("data").path("items")) {
                if (item.path("id").asLong() == taskId) {
                    String status = item.path("status").asText();
                    if (!"QUEUED".equals(status) && !"RUNNING".equals(status)) {
                        assertThat(status).isEqualTo("SUCCEEDED");
                        return;
                    }
                }
            }
            Thread.sleep(300);
        }
        throw new IllegalStateException("扫描任务超时：" + taskId);
    }
}