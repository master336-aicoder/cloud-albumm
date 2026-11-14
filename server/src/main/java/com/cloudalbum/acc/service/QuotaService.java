package com.cloudalbum.acc.service;

import com.cloudalbum.acc.api.AdminDtos;
import com.cloudalbum.acc.domain.AppUser;
import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class QuotaService {

    private final AppUserRepository userRepository;
    private final ApplicationEventPublisher events;

    @PersistenceContext
    private EntityManager entityManager;

    public AdminDtos.QuotaDto get(Long userId) {
        AppUser user = find(userId);
        return new AdminDtos.QuotaDto(user.getQuotaAssets(), usedAssets(userId),
                user.getQuotaBytes(), usedBytes(userId));
    }

    @Transactional
    public AdminDtos.QuotaDto update(Long userId, AdminDtos.UpdateQuotaRequest request, Long actorId) {
        AppUser user = find(userId);
        if (request.quotaAssets() != null && request.quotaAssets() < 0) {
            throw new BizException(ErrorCode.COM_002, "quotaAssets 不能为负");
        }
        if (request.quotaBytes() != null && request.quotaBytes() < 0) {
            throw new BizException(ErrorCode.COM_002, "quotaBytes 不能为负");
        }
        user.setQuotaAssets(request.quotaAssets());
        user.setQuotaBytes(request.quotaBytes());
        userRepository.save(user);
        events.publishEvent(AuditEvent.of(actorId, "QUOTA_UPDATE", "USER", userId));
        return get(userId);
    }

    /** 写入前校验；超限 409 CA-ACC-012，不阻止浏览。 */
    public void assertWithinQuota(Long userId, long addAssets, long addBytes) {
        AppUser user = find(userId);
        if (user.getQuotaAssets() != null && usedAssets(userId) + addAssets > user.getQuotaAssets()) {
            throw new BizException(ErrorCode.ACC_012, "资产数超出配额");
        }
        if (user.getQuotaBytes() != null && usedBytes(userId) + addBytes > user.getQuotaBytes()) {
            throw new BizException(ErrorCode.ACC_012, "存储字节超出配额");
        }
    }

    public long usedAssets(Long userId) {
        Number value = (Number) entityManager.createNativeQuery(
                        "select count(a.id) from asset a join library l on l.id = a.library_id "
                                + "where l.owner_id = :uid and a.status = 'ACTIVE'")
                .setParameter("uid", userId).getSingleResult();
        return value == null ? 0 : value.longValue();
    }

    public long usedBytes(Long userId) {
        Number value = (Number) entityManager.createNativeQuery(
                        "select coalesce(sum(a.size_bytes), 0) from asset a join library l on l.id = a.library_id "
                                + "where l.owner_id = :uid and a.status = 'ACTIVE'")
                .setParameter("uid", userId).getSingleResult();
        return value == null ? 0 : value.longValue();
    }

    public List<Long> ownedLibraryIds(Long userId) {
        return entityManager.createNativeQuery("select id from library where owner_id = :uid")
                .setParameter("uid", userId).getResultList();
    }

    private AppUser find(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "用户不存在"));
    }
}