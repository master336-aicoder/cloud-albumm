package com.cloudalbum.sync.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.sync.api.SyncDtos;
import com.cloudalbum.sync.domain.SyncOperation;
import com.cloudalbum.sync.repository.SyncOperationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Outbox 批量提交：按 opId 幂等、逐条结果、rev 乐观锁。 */
@Service
@RequiredArgsConstructor
public class SyncPushService {

    private final SyncOperationRepository operationRepository;
    private final AssetRepository assetRepository;
    private final ObjectMapper objectMapper;

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional
    public SyncDtos.PushResponse push(Long userId, List<SyncDtos.PushOperation> operations) {
        List<SyncDtos.PushResult> results = new ArrayList<>();
        int applied = 0;
        if (operations == null) {
            operations = List.of();
        }
        for (SyncDtos.PushOperation operation : operations) {
            SyncDtos.PushResult result;
            try {
                result = apply(userId, operation);
                if ("APPLIED".equals(result.status())) {
                    applied++;
                }
            } catch (BizException e) {
                result = new SyncDtos.PushResult(operation.opId(), "CONFLICT",
                        e.getErrorCode().getCode(), null, e.getMessage());
            } catch (Exception e) {
                result = new SyncDtos.PushResult(operation.opId(), "ERROR",
                        ErrorCode.COM_999.getCode(), null, "应用失败");
            }
            results.add(result);
        }
        return new SyncDtos.PushResponse(applied, results);
    }

    private SyncDtos.PushResult apply(Long userId, SyncDtos.PushOperation op) {
        var existing = operationRepository.findByUserIdAndOpId(userId, op.opId());
        if (existing.isPresent()) {
            return readResult(op.opId(), existing.get().getResultJson());
        }
        SyncDtos.PushResult result = switch (op.entityType().toUpperCase(Locale.ROOT)) {
            case "ASSET" -> applyAsset(op);
            case "FAVORITE" -> applyFavorite(userId, op);
            case "ALBUM", "TAG", "SHARE" -> new SyncDtos.PushResult(op.opId(), "SKIPPED",
                    null, null, "服务端独有实体，忽略客户端变更");
            default -> throw new BizException(ErrorCode.COM_002, "entityType 非法");
        };
        SyncOperation record = new SyncOperation();
        record.setUserId(userId);
        record.setOpId(op.opId());
        try {
            record.setResultJson(objectMapper.writeValueAsString(result));
        } catch (Exception ignored) {
            record.setResultJson("{}");
        }
        operationRepository.save(record);
        return result;
    }

    private SyncDtos.PushResult applyAsset(SyncDtos.PushOperation op) {
        Asset asset = assetRepository.findById(op.entityId())
                .orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        if ("DELETE".equalsIgnoreCase(op.op())) {
            asset.setStatus(com.cloudalbum.library.domain.AssetStatus.DELETED);
            asset.setDeletedAt(Instant.now());
            assetRepository.save(asset);
            return new SyncDtos.PushResult(op.opId(), "APPLIED", null, asset.getVersion(), null);
        }
        if (op.rev() != null && op.rev() != asset.getVersion()) {
            throw new BizException(ErrorCode.SYN_005);
        }
        Map<String, Object> payload = op.payload() == null ? Map.of() : op.payload();
        if (payload.get("description") != null) {
            asset.setDescription(String.valueOf(payload.get("description")));
        }
        if (payload.get("takenAt") != null) {
            try {
                asset.setTakenAt(Instant.parse(String.valueOf(payload.get("takenAt"))));
                asset.setTimeInferred(false);
            } catch (Exception e) {
                throw new BizException(ErrorCode.LIB_012);
            }
        }
        if (payload.get("rating") instanceof Number rating) {
            asset.setRating(rating.intValue());
        }
        if (payload.get("colorFlag") != null) {
            asset.setColorFlag(String.valueOf(payload.get("colorFlag")));
        }
        if (payload.get("pickFlag") != null) {
            asset.setPickFlag(String.valueOf(payload.get("pickFlag")));
        }
        asset = assetRepository.save(asset);
        return new SyncDtos.PushResult(op.opId(), "APPLIED", null, asset.getVersion(), null);
    }

    private SyncDtos.PushResult applyFavorite(Long userId, SyncDtos.PushOperation op) {
        boolean favorite = op.payload() == null || !Boolean.FALSE.equals(op.payload().get("favorite"));
        Number existing = (Number) entityManager.createNativeQuery(
                        "select count(*) from user_asset_state where user_id = :uid and asset_id = :aid")
                .setParameter("uid", userId).setParameter("aid", op.entityId()).getSingleResult();
        if (existing != null && existing.longValue() > 0) {
            entityManager.createNativeQuery("update user_asset_state set favorite = :fav, updated_at = CURRENT_TIMESTAMP "
                            + "where user_id = :uid and asset_id = :aid")
                    .setParameter("fav", favorite).setParameter("uid", userId)
                    .setParameter("aid", op.entityId()).executeUpdate();
        } else {
            entityManager.createNativeQuery("insert into user_asset_state (user_id, asset_id, favorite) "
                            + "values (:uid, :aid, :fav)")
                    .setParameter("uid", userId).setParameter("aid", op.entityId())
                    .setParameter("fav", favorite).executeUpdate();
        }
        return new SyncDtos.PushResult(op.opId(), "APPLIED", null, null, null);
    }

    private SyncDtos.PushResult readResult(String opId, String json) {
        try {
            return objectMapper.readValue(json, SyncDtos.PushResult.class);
        } catch (Exception e) {
            return new SyncDtos.PushResult(opId, "APPLIED", null, null, "重放幂等命中");
        }
    }
}