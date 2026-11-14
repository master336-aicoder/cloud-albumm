package com.cloudalbum.organize.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.AssetComment;
import com.cloudalbum.organize.domain.AssetReaction;
import com.cloudalbum.organize.domain.UserAssetState;
import com.cloudalbum.organize.repository.AssetCommentRepository;
import com.cloudalbum.organize.repository.AssetReactionRepository;
import com.cloudalbum.organize.repository.UserAssetStateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class InteractionService {

    private final UserAssetStateRepository stateRepository;
    private final AssetCommentRepository commentRepository;
    private final AssetReactionRepository reactionRepository;
    private final AssetRepository assetRepository;
    private final ApplicationEventPublisher events;

    @Transactional
    public OrgDtos.FavoriteState favorite(Long userId, Long assetId, boolean value) {
        assetRepository.findById(assetId).orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        UserAssetState state = stateRepository.findByUserIdAndAssetId(userId, assetId).orElseGet(() -> {
            UserAssetState created = new UserAssetState();
            created.setUserId(userId);
            created.setAssetId(assetId);
            return created;
        });
        state.setFavorite(value);
        stateRepository.save(state);
        return new OrgDtos.FavoriteState(value);
    }

    public List<OrgDtos.CommentItem> comments(Long assetId, int page, int size) {
        var result = commentRepository.findByAssetIdAndDeletedAtIsNullOrderByCreatedAtAsc(assetId,
                PageRequest.of(Math.max(0, page - 1), Math.min(Math.max(size, 1), 100)));
        return result.getContent().stream()
                .map(c -> new OrgDtos.CommentItem(c.getId(), c.getAssetId(), c.getUserId(), null,
                        c.getContent(), c.getCreatedAt()))
                .toList();
    }

    @Transactional
    public OrgDtos.CommentItem comment(Long userId, Long assetId, String content) {
        assetRepository.findById(assetId).orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        if (content == null || content.isBlank()) {
            throw new BizException(ErrorCode.COM_002, "评论内容不能为空");
        }
        AssetComment comment = new AssetComment();
        comment.setAssetId(assetId);
        comment.setUserId(userId);
        comment.setContent(content.trim());
        comment = commentRepository.save(comment);
        events.publishEvent(AuditEvent.of(userId, "COMMENT_CREATE", "ASSET", assetId));
        return new OrgDtos.CommentItem(comment.getId(), assetId, userId, null, comment.getContent(),
                Instant.now());
    }

    @Transactional
    public void deleteComment(Long commentId, Long userId, boolean owner) {
        AssetComment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "评论不存在"));
        if (!owner && !comment.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.ORG_007);
        }
        comment.setDeletedAt(Instant.now());
        commentRepository.save(comment);
        events.publishEvent(AuditEvent.of(userId, "COMMENT_DELETE", "ASSET", comment.getAssetId()));
    }

    @Transactional
    public OrgDtos.ReactionState react(Long userId, Long assetId, String kind, boolean add) {
        assetRepository.findById(assetId).orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        String normalized = kind == null ? "LIKE" : kind.trim().toUpperCase(Locale.ROOT);
        if (!"LIKE".equals(normalized) && !"LOVE".equals(normalized) && !"SMILE".equals(normalized)) {
            throw new BizException(ErrorCode.COM_002, "kind 仅支持 LIKE/LOVE/SMILE");
        }
        var existing = reactionRepository.findByAssetIdAndUserIdAndKind(assetId, userId, normalized);
        if (add && existing.isEmpty()) {
            AssetReaction reaction = new AssetReaction();
            reaction.setAssetId(assetId);
            reaction.setUserId(userId);
            reaction.setKind(normalized);
            reactionRepository.save(reaction);
        } else if (!add && existing.isPresent()) {
            reactionRepository.delete(existing.get());
        }
        long count = reactionRepository.countByAssetIdAndKind(assetId, normalized);
        boolean liked = reactionRepository.findByAssetIdAndUserIdAndKind(assetId, userId, normalized).isPresent();
        return new OrgDtos.ReactionState(normalized, count, liked);
    }
}