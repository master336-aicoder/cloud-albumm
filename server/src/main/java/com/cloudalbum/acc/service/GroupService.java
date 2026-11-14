package com.cloudalbum.acc.service;

import com.cloudalbum.acc.api.AdminDtos;
import com.cloudalbum.acc.domain.FamilyGroup;
import com.cloudalbum.acc.domain.Membership;
import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.acc.repository.FamilyGroupRepository;
import com.cloudalbum.acc.repository.MembershipRepository;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class GroupService {

    private final FamilyGroupRepository groupRepository;
    private final MembershipRepository membershipRepository;
    private final AppUserRepository userRepository;
    private final ApplicationEventPublisher events;

    public List<AdminDtos.GroupItem> list() {
        return groupRepository.findAllByOrderByIdAsc().stream()
                .map(g -> new AdminDtos.GroupItem(g.getId(), g.getName(), g.getOwnerId(),
                        membershipRepository.findByGroupIdOrderByIdAsc(g.getId()).size(), g.getCreatedAt()))
                .toList();
    }

    @Transactional
    public AdminDtos.GroupItem create(AdminDtos.CreateGroupRequest request, Long actorId) {
        FamilyGroup group = new FamilyGroup();
        group.setName(request.name().trim());
        group.setOwnerId(actorId);
        group = groupRepository.save(group);
        events.publishEvent(AuditEvent.of(actorId, "GROUP_CREATE", "GROUP", group.getId()));
        return new AdminDtos.GroupItem(group.getId(), group.getName(), group.getOwnerId(), 0, group.getCreatedAt());
    }

    public List<AdminDtos.MemberItem> members(Long groupId) {
        getEntity(groupId);
        return membershipRepository.findByGroupIdOrderByIdAsc(groupId).stream()
                .map(m -> userRepository.findById(m.getUserId())
                        .map(u -> new AdminDtos.MemberItem(u.getId(), u.getUsername(), u.getDisplayName(), m.getRole()))
                        .orElse(null))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @Transactional
    public AdminDtos.MemberItem addMember(Long groupId, AdminDtos.AddMemberRequest request, Long actorId) {
        getEntity(groupId);
        if (request.userId() == null) {
            throw new BizException(ErrorCode.COM_002, "userId 不能为空");
        }
        var user = userRepository.findById(request.userId())
                .orElseThrow(() -> new BizException(ErrorCode.COM_005, "用户不存在"));
        String role = request.role() == null || request.role().isBlank()
                ? "VIEWER" : request.role().toUpperCase(Locale.ROOT);
        if (!"EDITOR".equals(role) && !"VIEWER".equals(role)) {
            throw new BizException(ErrorCode.COM_002, "组角色仅支持 EDITOR/VIEWER");
        }
        if (membershipRepository.findByGroupIdAndUserId(groupId, request.userId()).isPresent()) {
            throw new BizException(ErrorCode.COM_006, "用户已是该组成员");
        }
        Membership membership = new Membership();
        membership.setGroupId(groupId);
        membership.setUserId(request.userId());
        membership.setRole(role);
        membershipRepository.save(membership);
        events.publishEvent(AuditEvent.of(actorId, "GROUP_MEMBER_ADD", "GROUP", groupId));
        return new AdminDtos.MemberItem(user.getId(), user.getUsername(), user.getDisplayName(), role);
    }

    @Transactional
    public void removeMember(Long groupId, Long userId, Long actorId) {
        getEntity(groupId);
        if (membershipRepository.findByGroupIdAndUserId(groupId, userId).isEmpty()) {
            throw new BizException(ErrorCode.COM_005, "成员不存在");
        }
        membershipRepository.deleteByGroupIdAndUserId(groupId, userId);
        events.publishEvent(AuditEvent.of(actorId, "GROUP_MEMBER_REMOVE", "GROUP", groupId));
    }

    public FamilyGroup getEntity(Long id) {
        return groupRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.COM_005, "家庭组不存在"));
    }
}