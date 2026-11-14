package com.cloudalbum.acc.service;

import com.cloudalbum.acc.api.AdminDtos;
import com.cloudalbum.acc.domain.AclGrant;
import com.cloudalbum.acc.repository.AclGrantRepository;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AclService {

    private static final Set<String> SUBJECTS = Set.of("USER", "GROUP");
    private static final Set<String> RESOURCES = Set.of("LIBRARY", "ALBUM", "ASSET");
    private static final Set<String> PERMISSIONS = Set.of("VIEW", "UPLOAD", "EDIT", "DELETE", "MANAGE");

    private final AclGrantRepository repository;
    private final ApplicationEventPublisher events;
    private final com.cloudalbum.acc.repository.AppUserRepository userRepository;
    private final com.cloudalbum.acc.repository.FamilyGroupRepository groupRepository;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public List<AdminDtos.GrantItem> list(String resourceType, Long resourceId) {
        List<AclGrant> grants;
        if (resourceType != null && !resourceType.isBlank() && resourceId != null) {
            grants = repository.findByResourceTypeAndResourceId(resourceType.toUpperCase(Locale.ROOT), resourceId);
        } else {
            grants = repository.findAll();
        }
        return grants.stream().map(this::toItem).toList();
    }

    @Transactional
    public AdminDtos.GrantItem create(AdminDtos.CreateGrantRequest request, Long actorId) {
        String subjectType = normalize(request.subjectType(), SUBJECTS, "subjectType");
        String resourceType = normalize(request.resourceType(), RESOURCES, "resourceType");
        String permission = normalize(request.permission(), PERMISSIONS, "permission");
        if (request.subjectId() == null || request.resourceId() == null) {
            throw new BizException(ErrorCode.COM_002, "subjectId/resourceId 不能为空");
        }
        assertSubjectExists(subjectType, request.subjectId());
        assertResourceExists(resourceType, request.resourceId());
        if (repository.existsBySubjectTypeAndSubjectIdAndResourceTypeAndResourceIdAndPermission(
                subjectType, request.subjectId(), resourceType, request.resourceId(), permission)) {
            throw new BizException(ErrorCode.COM_006, "授权已存在");
        }
        AclGrant grant = new AclGrant();
        grant.setSubjectType(subjectType);
        grant.setSubjectId(request.subjectId());
        grant.setResourceType(resourceType);
        grant.setResourceId(request.resourceId());
        grant.setPermission(permission);
        grant.setCreatedBy(actorId);
        grant = repository.save(grant);
        events.publishEvent(AuditEvent.of(actorId, "ACL_GRANT", "ACL", grant.getId()));
        return toItem(grant);
    }

    @Transactional
    public void revoke(Long id, Long actorId) {
        AclGrant grant = repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "授权不存在"));
        repository.delete(grant);
        events.publishEvent(AuditEvent.of(actorId, "ACL_REVOKE", "ACL", id));
    }

    private AdminDtos.GrantItem toItem(AclGrant grant) {
        return new AdminDtos.GrantItem(grant.getId(), grant.getSubjectType(), grant.getSubjectId(),
                grant.getResourceType(), grant.getResourceId(), grant.getPermission(), grant.getCreatedAt());
    }

    private void assertSubjectExists(String subjectType, Long subjectId) {
        if ("USER".equals(subjectType) && userRepository.findById(subjectId).isEmpty()) {
            throw new BizException(ErrorCode.COM_005, "用户不存在");
        }
        if ("GROUP".equals(subjectType) && groupRepository.findById(subjectId).isEmpty()) {
            throw new BizException(ErrorCode.COM_005, "家庭组不存在");
        }
    }

    private void assertResourceExists(String resourceType, Long resourceId) {
        String table = switch (resourceType) {
            case "LIBRARY" -> "library";
            case "ALBUM" -> "album";
            case "ASSET" -> "asset";
            default -> null;
        };
        if (table == null) {
            throw new BizException(ErrorCode.COM_005, "授权资源不存在");
        }
        Number count = (Number) entityManager.createNativeQuery(
                        "select count(*) from " + table + " where id = :id")
                .setParameter("id", resourceId).getSingleResult();
        if (count == null || count.longValue() == 0) {
            throw new BizException(ErrorCode.COM_005, "授权资源不存在");
        }
    }

    private String normalize(String raw, Set<String> allowed, String field) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(ErrorCode.COM_002, field + " 不能为空");
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(value)) {
            throw new BizException(ErrorCode.COM_002, field + " 非法");
        }
        return value;
    }
}