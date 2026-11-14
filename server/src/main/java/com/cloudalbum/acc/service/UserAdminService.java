package com.cloudalbum.acc.service;

import com.cloudalbum.acc.api.AdminDtos;
import com.cloudalbum.acc.domain.AppUser;
import com.cloudalbum.acc.domain.Permission;
import com.cloudalbum.acc.domain.Role;
import com.cloudalbum.acc.domain.UserStatus;
import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class UserAdminService {

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;

    @PersistenceContext
    private EntityManager entityManager;

    public PageResult<AdminDtos.UserItem> list(int page, int size, String role, String status) {
        int pageNumber = Math.max(1, page);
        int pageSize = Math.min(Math.max(1, size), 100);
        List<AppUser> all = userRepository.findAll(org.springframework.data.domain.Sort.by("id").ascending());
        List<AppUser> filtered = all.stream()
                .filter(u -> role == null || role.isBlank() || u.getRole().name().equalsIgnoreCase(role))
                .filter(u -> status == null || status.isBlank() || u.getStatus().name().equalsIgnoreCase(status))
                .toList();
        int from = Math.min((pageNumber - 1) * pageSize, filtered.size());
        int to = Math.min(from + pageSize, filtered.size());
        List<AdminDtos.UserItem> items = filtered.subList(from, to).stream().map(this::toItem).toList();
        return new PageResult<>(items, filtered.size(), pageNumber, pageSize, (long) pageNumber * pageSize < filtered.size());
    }

    public AdminDtos.UserItem get(Long id) {
        return toItem(find(id));
    }

    @Transactional
    public AdminDtos.UserItem create(AdminDtos.CreateUserRequest request, Long actorId) {
        String username = request.username().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByUsername(username)) {
            throw new BizException(ErrorCode.ACC_006);
        }
        AuthService.assertPasswordStrength(request.password());
        AppUser user = new AppUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName() == null || request.displayName().isBlank()
                ? username : request.displayName().trim());
        user.setEmail(request.email());
        user.setRole(parseRole(request.role(), Role.VIEWER));
        user.setStatus(UserStatus.ACTIVE);
        if (request.timezone() != null && !request.timezone().isBlank()) {
            validateZone(request.timezone());
            user.setTimezone(request.timezone());
        }
        user = userRepository.save(user);
        events.publishEvent(AuditEvent.of(actorId, "USER_CREATE", "USER", user.getId()));
        return toItem(user);
    }

    @Transactional
    public AdminDtos.UserItem update(Long id, AdminDtos.UpdateUserRequest request, Long actorId, String actorRole) {
        AppUser user = find(id);
        assertCanManage(actorRole, user);
        if (request.displayName() != null && !request.displayName().isBlank()) {
            user.setDisplayName(request.displayName().trim());
        }
        if (request.role() != null && !request.role().isBlank()) {
            Role next = parseRole(request.role(), user.getRole());
            if (user.getRole() == Role.OWNER && next != Role.OWNER && userRepository.countByRole("OWNER") <= 1) {
                throw new BizException(ErrorCode.ACC_008);
            }
            user.setRole(next);
        }
        if (request.status() != null && !request.status().isBlank()) {
            UserStatus next = parseStatus(request.status());
            if (next != UserStatus.ACTIVE && user.getRole() == Role.OWNER
                    && userRepository.countByRole("OWNER") <= 1) {
                throw new BizException(ErrorCode.ACC_008);
            }
            user.setStatus(next);
        }
        if (request.timezone() != null && !request.timezone().isBlank()) {
            validateZone(request.timezone());
            user.setTimezone(request.timezone());
        }
        if (request.resetPassword() != null && !request.resetPassword().isBlank()) {
            AuthService.assertPasswordStrength(request.resetPassword());
            user.setPasswordHash(passwordEncoder.encode(request.resetPassword()));
            user.setFailedAttempts(0);
            user.setLockedUntil(null);
        }
        user = userRepository.save(user);
        events.publishEvent(AuditEvent.of(actorId, "USER_UPDATE", "USER", id));
        return toItem(user);
    }

    /**
     * 删除用户：TRANSFER 把库/相册所有权移交，PURGE 连带清理索引（不留孤儿）。
     */
    @Transactional
    public void delete(Long id, String mode, Long transferTo, Long actorId, String actorRole) {
        if (id.equals(actorId)) {
            throw new BizException(ErrorCode.ACC_009);
        }
        AppUser user = find(id);
        assertCanManage(actorRole, user);
        if (user.getRole() == Role.OWNER && userRepository.countByRole("OWNER") <= 1) {
            throw new BizException(ErrorCode.ACC_008);
        }
        String strategy = mode == null || mode.isBlank() ? "PURGE" : mode.toUpperCase(Locale.ROOT);
        if ("TRANSFER".equals(strategy)) {
            if (transferTo == null) {
                throw new BizException(ErrorCode.COM_002, "transferTo 不能为空");
            }
            find(transferTo);
            entityManager.createNativeQuery("update library set owner_id = :to where owner_id = :from")
                    .setParameter("to", transferTo).setParameter("from", id).executeUpdate();
            entityManager.createNativeQuery("update album set owner_id = :to where owner_id = :from")
                    .setParameter("to", transferTo).setParameter("from", id).executeUpdate();
            entityManager.createNativeQuery("update family_group set owner_id = :to where owner_id = :from")
                    .setParameter("to", transferTo).setParameter("from", id).executeUpdate();
        } else if ("PURGE".equals(strategy)) {
            entityManager.createNativeQuery("delete from library where owner_id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.createNativeQuery("delete from share_link where owner_id = :id")
                    .setParameter("id", id).executeUpdate();
        } else {
            throw new BizException(ErrorCode.COM_002, "mode 仅支持 TRANSFER/PURGE");
        }
        userRepository.delete(user);
        events.publishEvent(AuditEvent.of(actorId, "USER_DELETE", "USER", id));
    }

    private void assertCanManage(String actorRole, AppUser target) {
        if ("ADMIN".equals(actorRole) && target.getRole() == Role.OWNER) {
            throw new BizException(ErrorCode.COM_004, "ADMIN 不能操作 OWNER");
        }
    }

    public AdminDtos.UserItem toItem(AppUser user) {
        List<String> permissions = Permission.of(user.getRole()).stream().map(Enum::name).sorted().toList();
        return new AdminDtos.UserItem(user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(),
                user.getRole().name(), permissions, user.getTimezone(), user.getStatus().name(), user.getCreatedAt());
    }

    public AppUser find(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.COM_005, "用户不存在"));
    }

    private Role parseRole(String raw, Role fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Role.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.COM_002, "角色非法");
        }
    }

    private UserStatus parseStatus(String raw) {
        try {
            return UserStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.COM_002, "状态非法");
        }
    }

    private void validateZone(String zone) {
        try {
            java.time.ZoneId.of(zone);
        } catch (Exception e) {
            throw new BizException(ErrorCode.COM_002, "时区非法");
        }
    }

    /** 供配额/设备等接口复用的日期标记。 */
    public String today() {
        return LocalDate.now().toString();
    }
}