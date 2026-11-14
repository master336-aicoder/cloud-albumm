package com.cloudalbum.acc.service;

import com.cloudalbum.acc.domain.AclGrant;
import com.cloudalbum.acc.repository.AclGrantRepository;
import com.cloudalbum.acc.repository.MembershipRepository;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 资源级授权判定：角色位图 ∪ ACL（含家庭组继承），默认拒绝。
 * 权限阶梯：MANAGE &gt; DELETE &gt; EDIT &gt; UPLOAD &gt; VIEW &gt; DOWNLOAD。
 */
@Service
@RequiredArgsConstructor
public class PermissionService {

    private static final List<String> LADDER = List.of("DOWNLOAD", "VIEW", "UPLOAD", "EDIT", "DELETE", "MANAGE");

    private final AclGrantRepository aclGrantRepository;
    private final MembershipRepository membershipRepository;
    private final com.cloudalbum.acc.repository.AppUserRepository userRepository;

    public void assertLibraryForUser(Long userId, Long libraryId, String required) {
        var user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.COM_003));
        assertLibrary(userId, user.getRole().name(), libraryId, required);
    }

    public boolean canView(Long userId, String role, String resourceType, Long resourceId) {
        return has(userId, role, resourceType, resourceId, "VIEW");
    }

    public boolean has(Long userId, String role, String resourceType, Long resourceId, String required) {
        if ("OWNER".equals(role) || "ADMIN".equals(role)) {
            return true;
        }
        if (roleAllows(role, required)) {
            return true;
        }
        if (resourceType == null || resourceId == null) {
            return false;
        }
        int need = rank(required);
        List<AclGrant> direct = aclGrantRepository
                .findBySubjectTypeAndSubjectId("USER", userId).stream()
                .filter(g -> matches(g, resourceType, resourceId))
                .toList();
        boolean aclOk = direct.stream().anyMatch(g -> rank(g.getPermission()) >= need);
        if (aclOk) {
            return true;
        }
        Set<Long> groups = membershipRepository.findByUserId(userId).stream()
                .map(m -> m.getGroupId()).collect(java.util.stream.Collectors.toSet());
        if (groups.isEmpty()) {
            return false;
        }
        return aclGrantRepository.findAll().stream()
                .filter(g -> "GROUP".equals(g.getSubjectType()) && groups.contains(g.getSubjectId()))
                .filter(g -> matches(g, resourceType, resourceId))
                .anyMatch(g -> rank(g.getPermission()) >= need);
    }

    public void assertLibrary(Long userId, String role, Long libraryId, String required) {
        if (!has(userId, role, "LIBRARY", libraryId, required)) {
            throw new BizException(ErrorCode.LIB_002);
        }
    }

    public void assertLibrary(CurrentUser user, Long libraryId, String required) {
        assertLibrary(user.id(), user.role(), libraryId, required);
    }

    public void assertAlbum(Long userId, String role, Long albumId, String required) {
        if (!has(userId, role, "ALBUM", albumId, required)) {
            throw new BizException(ErrorCode.COM_004, "无权访问该相册");
        }
    }

    private boolean matches(AclGrant grant, String resourceType, Long resourceId) {
        return grant.getResourceType().equals(resourceType) && grant.getResourceId().equals(resourceId);
    }

    private int rank(String permission) {
        int idx = LADDER.indexOf(permission);
        return idx < 0 ? -1 : idx;
    }

    private boolean roleAllows(String role, String required) {
        if ("EDITOR".equals(role)) {
            return rank(required) <= rank("DELETE");
        }
        if ("VIEWER".equals(role) || "GUEST".equals(role)) {
            return rank(required) <= rank("VIEW");
        }
        return false;
    }
}