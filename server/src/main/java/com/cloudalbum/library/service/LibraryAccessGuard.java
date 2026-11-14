package com.cloudalbum.library.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/**
 * 媒体库访问守卫：直接在 library 模块内判定角色位图与 ACL，避免 library→acc 反向依赖。
 * 权限阶梯：DOWNLOAD &lt; VIEW &lt; UPLOAD &lt; EDIT &lt; DELETE &lt; MANAGE。
 */
@Component
public class LibraryAccessGuard {

    private static final java.util.List<String> LADDER =
            java.util.List.of("DOWNLOAD", "VIEW", "UPLOAD", "EDIT", "DELETE", "MANAGE");

    @PersistenceContext
    private EntityManager entityManager;

    public void assertLibrary(Long userId, Long libraryId, String required) {
        if (userId == null) {
            throw new BizException(ErrorCode.COM_003);
        }
        String role = role(userId);
        if ("OWNER".equals(role) || "ADMIN".equals(role)) {
            return;
        }
        int need = rank(required);
        int allowed = switch (role) {
            case "EDITOR" -> rank("DELETE");
            case "VIEWER", "GUEST" -> rank("VIEW");
            default -> -1;
        };
        if (allowed >= need) {
            return;
        }
        Number direct = (Number) entityManager.createNativeQuery(
                        "select count(*) from acl_grant where subject_type = 'USER' and subject_id = :uid "
                                + "and resource_type = 'LIBRARY' and resource_id = :lid")
                .setParameter("uid", userId).setParameter("lid", libraryId).getSingleResult();
        if (direct != null && direct.longValue() > 0) {
            java.util.List<?> permissions = entityManager.createNativeQuery(
                            "select permission from acl_grant where subject_type = 'USER' and subject_id = :uid "
                                    + "and resource_type = 'LIBRARY' and resource_id = :lid")
                    .setParameter("uid", userId).setParameter("lid", libraryId).getResultList();
            for (Object permission : permissions) {
                if (rank(String.valueOf(permission)) >= need) {
                    return;
                }
            }
        }
        // 组继承 + 阶梯覆盖（更高权限视为包含低权限）
        Number group = (Number) entityManager.createNativeQuery(
                        "select count(*) from acl_grant g join membership m on m.group_id = g.subject_id "
                                + "where g.subject_type = 'GROUP' and m.user_id = :uid "
                                + "and g.resource_type = 'LIBRARY' and g.resource_id = :lid "
                                + "and (g.permission = :perm or "
                                + "  (g.permission = 'MANAGE') or "
                                + "  (g.permission = 'DELETE' and :need <= 4) or "
                                + "  (g.permission = 'EDIT' and :need <= 3) or "
                                + "  (g.permission = 'UPLOAD' and :need <= 2))")
                .setParameter("uid", userId).setParameter("lid", libraryId)
                .setParameter("perm", required).setParameter("need", need).getSingleResult();
        if (group != null && group.longValue() > 0) {
            return;
        }
        throw new BizException(ErrorCode.LIB_002);
    }

    private String role(Long userId) {
        Object value = entityManager.createNativeQuery("select role from app_user where id = :uid")
                .setParameter("uid", userId).getSingleResult();
        return value == null ? "" : String.valueOf(value);
    }

    private int rank(String permission) {
        int idx = LADDER.indexOf(permission);
        return idx < 0 ? 0 : idx;
    }
}