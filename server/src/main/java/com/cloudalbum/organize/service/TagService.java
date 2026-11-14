package com.cloudalbum.organize.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.service.LibraryService;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.AssetTag;
import com.cloudalbum.organize.domain.Tag;
import com.cloudalbum.organize.repository.AssetTagRepository;
import com.cloudalbum.organize.repository.TagRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TagService {

    private static final int MAX_TAGS_PER_ASSET = 20;

    private final TagRepository tagRepository;
    private final AssetTagRepository assetTagRepository;
    private final AssetRepository assetRepository;
    private final LibraryService libraryService;
    private final com.cloudalbum.acc.service.PermissionService permissionService;
    private final ApplicationEventPublisher events;

    public List<OrgDtos.TagItem> list(Long libraryId, Long parentId) {
        List<Tag> tags;
        if (libraryId == null) {
            tags = tagRepository.findAll();
        } else if (parentId != null) {
            tags = tagRepository.findByLibraryIdAndParentId(libraryId, parentId);
        } else {
            tags = tagRepository.findByLibraryIdOrderByNameAsc(libraryId);
        }
        return tags.stream().map(this::toItem).toList();
    }

    @Transactional
    public OrgDtos.TagItem create(OrgDtos.CreateTagRequest request, Long actorId) {
        permissionService.assertLibraryForUser(actorId, request.libraryId(), "EDIT");
        libraryService.getEntity(request.libraryId());
        String name = request.name().trim();
        if (!tagRepository.findByLibraryIdAndNameIgnoreCase(request.libraryId(), name).isEmpty()) {
            throw new BizException(ErrorCode.ORG_004);
        }
        if (request.parentId() != null) {
            Tag parent = getEntity(request.parentId());
            if (!parent.getLibraryId().equals(request.libraryId())) {
                throw new BizException(ErrorCode.COM_002, "父标签必须属于同一媒体库");
            }
            int depth = 1;
            Tag cursor = parent;
            while (cursor.getParentId() != null && depth < 9) {
                cursor = getEntity(cursor.getParentId());
                depth++;
            }
            if (depth > 8) {
                throw new BizException(ErrorCode.COM_002, "标签层级超过上限");
            }
        }
        Tag tag = new Tag();
        tag.setLibraryId(request.libraryId());
        tag.setName(name);
        tag.setParentId(request.parentId());
        tag.setColor(request.color());
        tag.setCreatedBy(actorId);
        tag = tagRepository.save(tag);
        events.publishEvent(AuditEvent.of(actorId, "TAG_CREATE", "TAG", tag.getId()));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.upsert("TAG", tag.getId(),
                tag.getLibraryId(), java.util.Map.of("name", tag.getName())));
        return toItem(tag);
    }

    @Transactional
    public void delete(Long id, Long actorId) {
        Tag tag = getEntity(id);
        permissionService.assertLibraryForUser(actorId, tag.getLibraryId(), "EDIT");
        // 子标签上移，不级联删除关联（ORG-R09）
        for (Tag child : tagRepository.findByParentId(id)) {
            child.setParentId(tag.getParentId());
            tagRepository.save(child);
        }
        assetTagRepository.findAll().stream()
                .filter(at -> at.getTagId().equals(id)).forEach(assetTagRepository::delete);
        tagRepository.delete(tag);
        events.publishEvent(AuditEvent.of(actorId, "TAG_DELETE", "TAG", id));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.delete("TAG", id, tag.getLibraryId()));
    }

    @Transactional
    public List<OrgDtos.TagItem> tagAsset(Long assetId, OrgDtos.TagAssetsRequest request, Long actorId) {
        var asset = assetRepository.findById(assetId)
                .orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        permissionService.assertLibraryForUser(actorId, asset.getLibraryId(), "EDIT");
        List<Tag> tags = new ArrayList<>();
        if (request.tagIds() != null) {
            for (Long tagId : request.tagIds()) {
                tags.add(getEntity(tagId));
            }
        }
        if (request.names() != null) {
            for (String name : request.names()) {
                String trimmed = name == null ? "" : name.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                List<Tag> existing = tagRepository.findByLibraryIdAndNameIgnoreCase(asset.getLibraryId(), trimmed);
                if (existing.isEmpty()) {
                    Tag tag = new Tag();
                    tag.setLibraryId(asset.getLibraryId());
                    tag.setName(trimmed);
                    tag.setCreatedBy(actorId);
                    tags.add(tagRepository.save(tag));
                } else {
                    tags.add(existing.get(0));
                }
            }
        }
        for (Tag tag : tags) {
            if (!tag.getLibraryId().equals(asset.getLibraryId())) {
                throw new BizException(ErrorCode.COM_002, "标签不属于该资产的媒体库");
            }
        }
        int current = assetTagRepository.findByAssetId(assetId).size();
        int added = 0;
        for (Tag tag : tags) {
            if (assetTagRepository.existsByAssetIdAndTagId(assetId, tag.getId())) {
                continue;
            }
            if (current + added >= MAX_TAGS_PER_ASSET) {
                throw new BizException(ErrorCode.ORG_005);
            }
            AssetTag link = new AssetTag();
            link.setAssetId(assetId);
            link.setTagId(tag.getId());
            assetTagRepository.save(link);
            added++;
        }
        events.publishEvent(AuditEvent.of(actorId, "ASSET_TAG", "ASSET", assetId));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.upsert("ASSET", assetId,
                asset.getLibraryId(), java.util.Map.of("tags", tags.size())));
        return assetTagRepository.findByAssetId(assetId).stream()
                .map(at -> tagRepository.findById(at.getTagId()).orElse(null))
                .filter(java.util.Objects::nonNull).map(this::toItem).toList();
    }

    public List<OrgDtos.TagItem> tagsOfAsset(Long assetId) {
        assetRepository.findById(assetId).orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        return assetTagRepository.findByAssetId(assetId).stream()
                .map(at -> tagRepository.findById(at.getTagId()).orElse(null))
                .filter(java.util.Objects::nonNull)
                .map(this::toItem)
                .toList();
    }

    @Transactional
    public void untag(Long assetId, Long tagId, Long actorId) {
        assetRepository.findById(assetId).orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        permissionService.assertLibraryForUser(actorId,
                assetRepository.findById(assetId).get().getLibraryId(), "EDIT");
        if (!assetTagRepository.existsByAssetIdAndTagId(assetId, tagId)) {
            throw new BizException(ErrorCode.COM_005, "标签关联不存在");
        }
        assetTagRepository.deleteByAssetIdAndTagId(assetId, tagId);
        events.publishEvent(AuditEvent.of(actorId, "ASSET_UNTAG", "ASSET", assetId));
    }

    public Tag getEntity(Long id) {
        return tagRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.COM_005, "标签不存在"));
    }

    public OrgDtos.TagItem toItem(Tag tag) {
        return new OrgDtos.TagItem(tag.getId(), tag.getName(), tag.getLibraryId(), tag.getParentId(),
                tag.getColor(), assetTagRepository.countByTagId(tag.getId()));
    }
}