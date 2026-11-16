package com.cloudalbum.tree.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.util.PathGuard;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.organize.domain.Album;
import com.cloudalbum.organize.domain.Person;
import com.cloudalbum.organize.domain.Tag;
import com.cloudalbum.organize.repository.AlbumRepository;
import com.cloudalbum.organize.repository.PersonRepository;
import com.cloudalbum.organize.repository.TagRepository;
import com.cloudalbum.storage.domain.BackendStatus;
import com.cloudalbum.storage.domain.StorageBackend;
import com.cloudalbum.storage.repository.StorageBackendRepository;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageEntry;
import com.cloudalbum.tree.api.TreeDtos;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TreeService {

    private static final int MAX_LIMIT = 200;

    private final LibraryRepository libraryRepository;
    private final StorageBackendRepository backendRepository;
    private final AlbumRepository albumRepository;
    private final TagRepository tagRepository;
    private final PersonRepository personRepository;
    private final AssetRepository assetRepository;
    private final AdapterFactory adapterFactory;

    @PersistenceContext
    private EntityManager entityManager;

    public TreeDtos.TreePage children(String source, String parent, int limit, String cursor,
                                      boolean includeStat) {
        String normalized = source == null ? "" : source.toLowerCase();
        int size = Math.min(Math.max(limit, 1), MAX_LIMIT);
        int skip = 0;
        String after = decode(cursor);
        List<TreeDtos.TreeNode> nodes = switch (normalized) {
            case "library" -> libraryNodes();
            case "storage" -> (parent == null || parent.isBlank()) ? storageNodes() : throwBad("storage 无子节点");
            case "album" -> albumNodes(parent);
            case "tag" -> tagNodes(parent);
            case "person" -> personNodes();
            case "dir" -> dirNodes(parent, includeStat);
            default -> throw new BizException(ErrorCode.TRE_001);
        };
        if (after != null) {
            for (int i = 0; i < nodes.size(); i++) {
                if (nodes.get(i).label().equals(after)) {
                    skip = i + 1;
                    break;
                }
            }
        }
        List<TreeDtos.TreeNode> page = nodes.stream().skip(skip).limit(size).toList();
        boolean more = nodes.size() > skip + page.size();
        String next = more && !page.isEmpty() ? encode(page.get(page.size() - 1).label()) : null;
        return new TreeDtos.TreePage(page, next);
    }

    public List<TreeDtos.TreeNode> path(String id) {
        if (id == null || id.isBlank()) {
            throw new BizException(ErrorCode.TRE_002);
        }
        String[] parts = id.split(":", 3);
        if (parts.length < 2) {
            throw new BizException(ErrorCode.TRE_002);
        }
        return switch (parts[0]) {
            case "dir" -> dirPath(parts);
            case "album" -> albumPath(Long.parseLong(parts[1]));
            case "tag" -> tagPath(Long.parseLong(parts[1]));
            default -> List.of(singleNode(id));
        };
    }

    public TreeDtos.TreeSearch search(String source, String q, int limit) {
        String keyword = q == null ? "" : q.toLowerCase();
        int max = Math.min(Math.max(limit, 1), 100);
        List<TreeDtos.TreeNode> candidates = switch (source == null ? "" : source) {
            case "album" -> albumRepository.findAll().stream().map(this::albumNode).toList();
            case "tag" -> tagRepository.findAll().stream().map(this::tagNode).toList();
            case "person" -> personNodes();
            case "library" -> libraryNodes();
            case "storage" -> storageNodes();
            default -> List.of();
        };
        List<TreeDtos.TreePathMatch> matches = new ArrayList<>();
        for (TreeDtos.TreeNode node : candidates) {
            if (node.label().toLowerCase().contains(keyword)) {
                matches.add(new TreeDtos.TreePathMatch(node, path(node.id())));
                if (matches.size() >= max) {
                    break;
                }
            }
        }
        return new TreeDtos.TreeSearch(matches);
    }

    @Transactional
    public TreeDtos.TreeNode mkdir(TreeDtos.MkdirRequest request) {
        String parent = request.parentId();
        if (parent == null || !parent.startsWith("dir:")) {
            throw new BizException(ErrorCode.TRE_001, "仅支持在目录节点下创建");
        }
        String[] parts = parent.split(":", 3);
        if (parts.length < 3) {
            throw new BizException(ErrorCode.TRE_002);
        }
        Long backendId = Long.parseLong(parts[1]);
        String parentPath = relativeDir(parts[2]);
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isEmpty() || name.contains("/") || name.contains("\\") || "..".equals(name)) {
            throw new BizException(ErrorCode.TRE_002, "目录名非法");
        }
        String path = parentPath.isEmpty() ? name : parentPath + "/" + name;
        StorageBackend backend = backendRepository.findById(backendId)
                .orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        StorageAdapter adapter = adapterFactory.get(backend);
        if (!adapter.capabilities().canWrite()) {
            throw new BizException(ErrorCode.TRE_004, "该存储为只读挂载");
        }
        adapter.mkdir(path);
        return dirNode(backendId, path, name, adapter);
    }

    @Transactional
    public void delete(TreeDtos.DeleteRequest request) {
        String id = request.id();
        if (id == null || !id.startsWith("dir:")) {
            throw new BizException(ErrorCode.TRE_001, "目录删除接口仅处理目录节点");
        }
        String[] parts = id.split(":", 3);
        Long backendId = Long.parseLong(parts[1]);
        String path = relativeDir(parts[2]);
        if (path.isEmpty()) {
            throw new BizException(ErrorCode.TRE_002, "不能删除存储根目录");
        }
        StorageBackend backend = backendRepository.findById(backendId)
                .orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        StorageAdapter adapter = adapterFactory.get(backend);
        deleteRecursive(adapter, path);
        entityManager.createNativeQuery("delete from asset where backend_id = :bid "
                        + "and (storage_key = :path or storage_key like :prefix)")
                .setParameter("bid", backendId)
                .setParameter("path", path)
                .setParameter("prefix", path + "/%")
                .executeUpdate();
    }

    @Transactional
    public TreeDtos.TreeNode copy(TreeDtos.CopyRequest request) {
        String source = request.sourceId();
        if (source == null || !source.startsWith("dir:")) {
            throw new BizException(ErrorCode.TRE_001, "复制接口仅支持目录节点");
        }
        String[] src = source.split(":", 3);
        Long backendId = Long.parseLong(src[1]);
        String oldPath = relativeDir(src[2]);
        if (oldPath.isEmpty()) {
            throw new BizException(ErrorCode.TRE_002, "不能复制存储根目录");
        }
        String[] target = request.targetId().split(":", 3);
        if (target.length < 3 || !target[1].equals(String.valueOf(backendId))) {
            throw new BizException(ErrorCode.TRE_003, "不支持跨存储复制");
        }
        String targetDir = relativeDir(target[2]);
        if (targetDir.equals(oldPath) || targetDir.startsWith(oldPath + "/")) {
            throw new BizException(ErrorCode.TRE_003, "目标不能是自身或后代");
        }
        String name = request.newName() == null || request.newName().isBlank()
                ? oldPath.substring(oldPath.lastIndexOf('/') + 1) + "-副本" : request.newName().trim();
        String newPath = (targetDir.isEmpty() ? "" : targetDir + "/") + name;
        if (newPath.equals(oldPath)) {
            throw new BizException(ErrorCode.TRE_006);
        }
        StorageBackend backend = backendRepository.findById(backendId)
                .orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        StorageAdapter adapter = adapterFactory.get(backend);
        if (!adapter.capabilities().canWrite()) {
            throw new BizException(ErrorCode.TRE_004, "该存储为只读挂载");
        }
        if (exists(adapter, newPath)) {
            throw new BizException(ErrorCode.TRE_006);
        }
        copyRecursive(adapter, oldPath, newPath);
        return dirNode(backendId, newPath, name, adapter);
    }

    private void deleteRecursive(StorageAdapter adapter, String path) {
        List<StorageEntry> entries = adapter.list(path, ListOptions.firstPage());
        for (StorageEntry entry : entries) {
            if (entry.directory()) {
                deleteRecursive(adapter, entry.path());
            } else {
                adapter.delete(entry.path());
            }
        }
        adapter.delete(path);
    }

    private void copyRecursive(StorageAdapter adapter, String from, String to) {
        StorageEntry source = adapter.stat(from);
        if (!source.directory()) {
            try (InputStream in = adapter.openRead(from, null);
                 OutputStream out = adapter.openWrite(to, com.cloudalbum.storage.spi.WriteMode.CREATE)) {
                in.transferTo(out);
            } catch (java.io.IOException e) {
                throw new BizException(ErrorCode.STO_002, "复制失败：" + e.getMessage());
            }
            return;
        }
        adapter.mkdir(to);
        for (StorageEntry entry : adapter.list(from, ListOptions.firstPage())) {
            copyRecursive(adapter, entry.path(), to + "/" + entry.name());
        }
    }

    @Transactional
    public TreeDtos.MoveResponse move(TreeDtos.MoveRequest request) {
        String source = request.sourceId();
        if (source == null) {
            throw new BizException(ErrorCode.TRE_001);
        }
        if (source.startsWith("dir:")) {
            return moveDir(request);
        }
        if (source.startsWith("album:")) {
            return moveAlbum(request);
        }
        if (source.startsWith("tag:")) {
            return moveTag(request);
        }
        if (source.startsWith("person:")) {
            return movePerson(request);
        }
        throw new BizException(ErrorCode.TRE_004);
    }

    private TreeDtos.MoveResponse moveDir(TreeDtos.MoveRequest request) {
        String[] src = request.sourceId().split(":", 3);
        if (src.length < 3) {
            throw new BizException(ErrorCode.TRE_002);
        }
        Long backendId = Long.parseLong(src[1]);
        String oldPath = relativeDir(src[2]);
        // 未指定目标父级时仅重命名，保持原父目录不变（避免重命名时移动目录到根）
        String targetDir = oldPath.contains("/") ? oldPath.substring(0, oldPath.lastIndexOf('/')) : "";
        if (request.targetId() != null) {
            String[] target = request.targetId().split(":", 3);
            if (target.length < 3 || !target[1].equals(String.valueOf(backendId))) {
                throw new BizException(ErrorCode.TRE_003, "不支持跨存储移动");
            }
            targetDir = relativeDir(target[2]);
            if (targetDir.equals(oldPath) || targetDir.startsWith(oldPath + "/")) {
                throw new BizException(ErrorCode.TRE_003, "目标不能是自身或后代");
            }
        }
        if (targetDir.split("/").length > 64) {
            throw new BizException(ErrorCode.TRE_005);
        }
        String name = request.newName() == null || request.newName().isBlank()
                ? oldPath.substring(oldPath.lastIndexOf('/') + 1) : request.newName().trim();
        String newPath = (targetDir.isEmpty() ? "" : targetDir + "/") + name;
        StorageBackend backend = backendRepository.findById(backendId)
                .orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        StorageAdapter adapter = adapterFactory.get(backend);
        if (!adapter.capabilities().canMove()) {
            throw new BizException(ErrorCode.TRE_004);
        }
        if (exists(adapter, newPath) && !newPath.equals(oldPath)) {
            throw new BizException(ErrorCode.TRE_006);
        }
        adapter.move(oldPath, newPath);
        entityManager.createNativeQuery("update asset set storage_key = :new where storage_key = :old")
                .setParameter("new", newPath).setParameter("old", oldPath).executeUpdate();
        entityManager.createNativeQuery("update asset set storage_key = replace(storage_key, :oldPrefix, :newPrefix) "
                        + "where storage_key like :likePrefix")
                .setParameter("oldPrefix", oldPath + "/").setParameter("newPrefix", newPath + "/")
                .setParameter("likePrefix", oldPath + "/%").executeUpdate();
        return new TreeDtos.MoveResponse(true,
                dirNode(backendId, newPath, name, adapter));
    }

    private TreeDtos.MoveResponse moveAlbum(TreeDtos.MoveRequest request) {
        Long id = Long.parseLong(request.sourceId().split(":")[1]);
        Album album = albumRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        if (request.newName() != null && !request.newName().isBlank()) {
            album.setName(request.newName().trim());
        }
        if (request.targetId() != null && request.targetId().startsWith("album:")) {
            Long parentId = Long.parseLong(request.targetId().split(":")[1]);
            if (parentId.equals(id)) {
                throw new BizException(ErrorCode.TRE_003);
            }
            Album parent = albumRepository.findById(parentId)
                    .orElseThrow(() -> new BizException(ErrorCode.TRE_002));
            if (!parent.getLibraryId().equals(album.getLibraryId())) {
                throw new BizException(ErrorCode.TRE_003, "不支持跨库移动");
            }
            album.setParentId(parentId);
        }
        albumRepository.save(album);
        return new TreeDtos.MoveResponse(true, albumNode(album));
    }

    private TreeDtos.MoveResponse moveTag(TreeDtos.MoveRequest request) {
        Long id = Long.parseLong(request.sourceId().split(":")[1]);
        Tag tag = tagRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        if (request.newName() != null && !request.newName().isBlank()) {
            boolean exists = tagRepository.findByLibraryIdAndNameIgnoreCase(tag.getLibraryId(), request.newName())
                    .stream().anyMatch(t -> !t.getId().equals(id));
            if (exists) {
                throw new BizException(ErrorCode.TRE_006);
            }
            tag.setName(request.newName().trim());
        }
        if (request.targetId() != null && request.targetId().startsWith("tag:")) {
            Long parentId = Long.parseLong(request.targetId().split(":")[1]);
            if (parentId.equals(id)) {
                throw new BizException(ErrorCode.TRE_003);
            }
            tag.setParentId(parentId);
        }
        tagRepository.save(tag);
        return new TreeDtos.MoveResponse(true, tagNode(tag));
    }

    private TreeDtos.MoveResponse movePerson(TreeDtos.MoveRequest request) {
        Long id = Long.parseLong(request.sourceId().split(":")[1]);
        Person person = personRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        if (request.newName() == null || request.newName().isBlank()) {
            throw new BizException(ErrorCode.TRE_004);
        }
        person.setName(request.newName().trim());
        personRepository.save(person);
        return new TreeDtos.MoveResponse(true, personNode(person));
    }

    private List<TreeDtos.TreeNode> libraryNodes() {
        return libraryRepository.findAllByOrderByIdAsc().stream()
                .map(l -> new TreeDtos.TreeNode("library:" + l.getId(), null, "library", l.getName(),
                        !albumRepository.findByLibraryIdOrderByIdAsc(l.getId()).isEmpty(), l.getAssetCount(),
                        List.of(), caps(false, false, false)))
                .toList();
    }

    private List<TreeDtos.TreeNode> storageNodes() {
        return backendRepository.findAllByOrderByIdAsc().stream().map(backend -> {
            List<String> badges = new ArrayList<>();
            if (backend.getStatus() == BackendStatus.OFFLINE || backend.getStatus() == BackendStatus.AUTH_FAILED) {
                badges.add("offline");
            }
            if (backend.isReadOnly()) {
                badges.add("readonly");
            }
            return new TreeDtos.TreeNode("storage:" + backend.getId(), null, "storage", backend.getName(),
                    true, null, badges, caps(false, false, false));
        }).toList();
    }

    private List<TreeDtos.TreeNode> albumNodes(String parent) {
        List<Album> albums;
        if (parent == null) {
            albums = albumRepository.findAll().stream().filter(a -> a.getParentId() == null).toList();
        } else {
            Long parentId = parseId(parent, "album:");
            albums = albumRepository.findByParentId(parentId);
        }
        return albums.stream().map(this::albumNode).toList();
    }

    private TreeDtos.TreeNode albumNode(Album album) {
        boolean hasChildren = !albumRepository.findByParentId(album.getId()).isEmpty();
        return new TreeDtos.TreeNode("album:" + album.getId(),
                album.getParentId() == null ? null : "album:" + album.getParentId(),
                "album", album.getName(), hasChildren, album.getAssetCount(), List.of(),
                caps(true, true, true, true));
    }

    private List<TreeDtos.TreeNode> tagNodes(String parent) {
        List<Tag> tags;
        if (parent == null) {
            tags = tagRepository.findAll().stream().filter(t -> t.getParentId() == null).toList();
        } else {
            tags = tagRepository.findByParentId(parseId(parent, "tag:"));
        }
        return tags.stream().map(this::tagNode).toList();
    }

    private TreeDtos.TreeNode tagNode(Tag tag) {
        boolean hasChildren = !tagRepository.findByParentId(tag.getId()).isEmpty();
        return new TreeDtos.TreeNode("tag:" + tag.getId(),
                tag.getParentId() == null ? null : "tag:" + tag.getParentId(),
                "tag", tag.getName(), hasChildren, null, List.of(), caps(true, true, true, true));
    }

    private List<TreeDtos.TreeNode> personNodes() {
        return personRepository.findAll().stream().map(this::personNode).toList();
    }

    private TreeDtos.TreeNode personNode(Person person) {
        return new TreeDtos.TreeNode("person:" + person.getId(), null, "person",
                person.getName() == null ? "未命名" : person.getName(), false, (long) person.getFaceCount(),
                List.of(), caps(false, false, true));
    }

    private List<TreeDtos.TreeNode> dirNodes(String parent, boolean includeStat) {
        if (parent == null || parent.isBlank()) {
            return storageNodes();
        }
        String[] parts = parent.split(":", 3);
        if (parts.length < 3) {
            throw new BizException(ErrorCode.TRE_002);
        }
        Long backendId = Long.parseLong(parts[1]);
        String path = relativeDir(parts[2]);
        StorageBackend backend = backendRepository.findById(backendId)
                .orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        StorageAdapter adapter = adapterFactory.get(backend);
        List<StorageEntry> entries = adapter.list(path, new ListOptions(MAX_LIMIT, null, false));
        List<TreeDtos.TreeNode> nodes = new ArrayList<>();
        for (StorageEntry entry : entries) {
            if (!entry.directory()) {
                continue;
            }
            Long count = includeStat ? countDir(backendId, entry.path()) : null;
            nodes.add(dirNode(backendId, entry.path(), entry.name(), adapter, count));
        }
        nodes.sort(Comparator.comparing(TreeDtos.TreeNode::label, String.CASE_INSENSITIVE_ORDER));
        return nodes;
    }

    private TreeDtos.TreeNode dirNode(Long backendId, String path, String label, StorageAdapter adapter) {
        return dirNode(backendId, path, label, adapter, null);
    }

    private TreeDtos.TreeNode dirNode(Long backendId, String path, String label, StorageAdapter adapter,
                                      Long count) {
        boolean writable = adapter.capabilities().canWrite();
        return new TreeDtos.TreeNode("dir:" + backendId + ":" + path,
                "dir:" + backendId + ":" + parentOf(path), "dir", label, true, count, List.of(),
                caps(writable, writable, writable, writable));
    }

    private List<TreeDtos.TreeNode> dirPath(String[] parts) {
        Long backendId = Long.parseLong(parts[1]);
        String path = relativeDir(parts[2]);
        List<TreeDtos.TreeNode> chain = new ArrayList<>();
        chain.add(new TreeDtos.TreeNode("dir:" + backendId + ":/", null, "dir", "/", true, null,
                List.of(), caps(false, false, false)));
        String cursor = "";
        for (String segment : path.split("/")) {
            if (segment.isBlank()) {
                continue;
            }
            cursor = cursor + "/" + segment;
            chain.add(new TreeDtos.TreeNode("dir:" + backendId + ":" + cursor,
                    "dir:" + backendId + ":" + parentOf(cursor), "dir", segment, true, null,
                    List.of(), caps(false, false, false)));
        }
        return chain;
    }

    private List<TreeDtos.TreeNode> albumPath(Long id) {
        List<Album> chain = new ArrayList<>();
        Album cursor = albumRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        chain.add(0, cursor);
        int guard = 0;
        while (cursor.getParentId() != null && guard++ < 64) {
            cursor = albumRepository.findById(cursor.getParentId()).orElse(null);
            if (cursor == null) {
                break;
            }
            chain.add(0, cursor);
        }
        return chain.stream().map(this::albumNode).toList();
    }

    private List<TreeDtos.TreeNode> tagPath(Long id) {
        List<Tag> chain = new ArrayList<>();
        Tag cursor = tagRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        chain.add(0, cursor);
        int guard = 0;
        while (cursor.getParentId() != null && guard++ < 64) {
            cursor = tagRepository.findById(cursor.getParentId()).orElse(null);
            if (cursor == null) {
                break;
            }
            chain.add(0, cursor);
        }
        return chain.stream().map(this::tagNode).toList();
    }

    private TreeDtos.TreeNode singleNode(String id) {
        if (id.startsWith("person:")) {
            return personRepository.findById(Long.parseLong(id.split(":")[1]))
                    .map(this::personNode).orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        }
        if (id.startsWith("library:")) {
            return libraryRepository.findById(Long.parseLong(id.split(":")[1]))
                    .map(l -> new TreeDtos.TreeNode(id, null, "library", l.getName(), false, l.getAssetCount(),
                            List.of(), caps(false, false, false)))
                    .orElseThrow(() -> new BizException(ErrorCode.TRE_002));
        }
        throw new BizException(ErrorCode.TRE_002);
    }

    private Long countDir(Long backendId, String path) {
        Number value = (Number) entityManager.createNativeQuery(
                        "select count(*) from asset where backend_id = :bid and storage_key like :prefix")
                .setParameter("bid", backendId).setParameter("prefix", path + "/%").getSingleResult();
        return value == null ? null : value.longValue();
    }

    private boolean exists(StorageAdapter adapter, String path) {
        try {
            adapter.stat(path);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String relativeDir(String raw) {
        if (raw == null || raw.isBlank() || "/".equals(raw)) {
            return "";
        }
        return PathGuard.normalize(raw.startsWith("/") ? raw.substring(1) : raw);
    }

    private String displayPath(String path) {
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return "/";
        }
        return path.startsWith("/") ? path : "/" + path;
    }

    private String parentOf(String path) {
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return "/";
        }
        int idx = path.lastIndexOf('/');
        return idx <= 0 ? "/" : path.substring(0, idx);
    }

    private TreeDtos.Capabilities caps(boolean drag, boolean drop, boolean rename) {
        return new TreeDtos.Capabilities(drag, drop, rename, false);
    }

    private TreeDtos.Capabilities caps(boolean drag, boolean drop, boolean rename, boolean delete) {
        return new TreeDtos.Capabilities(drag, drop, rename, delete);
    }

    private Long parseId(String value, String prefix) {
        try {
            return Long.parseLong(value.substring(prefix.length()));
        } catch (Exception e) {
            throw new BizException(ErrorCode.TRE_008, "节点 ID 非法");
        }
    }

    private List<TreeDtos.TreeNode> throwBad(String message) {
        throw new BizException(ErrorCode.TRE_001, message);
    }

    private String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private String decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new BizException(ErrorCode.TRE_008);
        }
    }
}
