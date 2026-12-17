package com.sapphire.hawe.group.service;

import com.sapphire.hawe.badge.dto.FeaturedBadgeView;
import com.sapphire.hawe.badge.service.BadgeQueryService;
import com.sapphire.hawe.global.dto.PageResponse;
import com.sapphire.hawe.global.exception.BusinessException;
import com.sapphire.hawe.global.time.SeoulTime;
import com.sapphire.hawe.global.storage.FileStorage;
import com.sapphire.hawe.global.storage.FileCleanup;
import com.sapphire.hawe.group.dao.GroupMapper;
import com.sapphire.hawe.group.dao.GroupMemberMapper;
import com.sapphire.hawe.group.dao.GroupMissionSlotMapper;
import com.sapphire.hawe.group.dao.GroupMemberRow;
import com.sapphire.hawe.group.domain.Group;
import com.sapphire.hawe.group.domain.GroupMember;
import com.sapphire.hawe.group.dto.GroupMemberResponse;
import com.sapphire.hawe.group.dto.JoinRequest;
import com.sapphire.hawe.group.dto.JoinResponse;
import com.sapphire.hawe.notification.dao.NotificationMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;


@Service
public class MembershipService {
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private final GroupMapper groupMapper;
    private final GroupMemberMapper groupMemberMapper;
    private final GroupMissionSlotMapper slotMapper;
    private final FileStorage storage;
    private final FileCleanup fileCleanup;
    private final NotificationMapper notifications;
    private final InviteService inviteService;
    private final GroupAccessGuard guard;
    private final BadgeQueryService badges;

    public MembershipService(GroupMapper groupMapper, GroupMemberMapper groupMemberMapper,
            GroupMissionSlotMapper slotMapper, FileStorage storage, FileCleanup fileCleanup,
            NotificationMapper notifications, InviteService inviteService, GroupAccessGuard guard,
            BadgeQueryService badges) {
        this.groupMapper = groupMapper;
        this.groupMemberMapper = groupMemberMapper;
        this.slotMapper = slotMapper;
        this.storage = storage;
        this.fileCleanup = fileCleanup;
        this.notifications = notifications;
        this.inviteService = inviteService;
        this.guard = guard;
        this.badges = badges;
    }

    public PageResponse<GroupMemberResponse> listMembers(Long userId, Long groupId, int page, int size) {
        guard.requireGroupAndMember(groupId, userId);

        int safePage = Math.max(page, 0);
        int safeSize = clampSize(size);
        List<GroupMemberRow> rows = groupMemberMapper.findMembersByGroupId(groupId, (long) safePage * safeSize,
                safeSize, SeoulTime.today().withDayOfMonth(1));
        long total = groupMemberMapper.countByGroupId(groupId);

        Map<Long, FeaturedBadgeView> featured = badges.featuredBadges(
                rows.stream().map(GroupMemberRow::getUserId).toList());

        List<GroupMemberResponse> content = rows.stream()
                .map(row -> new GroupMemberResponse(row.getUserId(), row.getNickname(), row.getCharacterKey(),
                        row.getProfileImageUrl() == null ? null : storage.publicUrl(row.getProfileImageUrl()),
                        row.isGroupProfile(), row.getRole(),
                        row.getSubmissionCountThisMonth(), row.isStampedToday(), featured.get(row.getUserId())))
                .toList();
        return PageResponse.of(content, safePage, safeSize, total);
    }

    @Transactional
    public JoinResponse join(Long userId, JoinRequest request) {
        Group group = inviteService.findJoinableGroup(userId, request.code(), true);
        Long groupId = group.getId();

        GroupMember member = new GroupMember();
        member.setGroupId(groupId);
        member.setUserId(userId);
        member.setRole(GroupMember.ROLE_MEMBER);
        try {
            groupMemberMapper.insert(member);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(GroupErrorCode.ALREADY_MEMBER);
        }

        return new JoinResponse(group.getId(), group.getName());
    }

    @Transactional
    public void leaveGroup(Long userId, Long groupId, Long successorUserId) {
        Group group = guard.requireGroupForUpdate(groupId);
        GroupMember membership = guard.requireMembership(groupId, userId);
        if (!GroupMember.ROLE_OWNER.equals(membership.getRole())) {
            notifications.deleteByGroupIdAndToUserId(groupId, userId);
            groupMemberMapper.deleteByGroupIdAndUserId(groupId, userId);
            fileCleanup.deleteAfterCommit(java.util.Collections.singletonList(membership.getProfileImageUrlOverride()));
            return;
        }
        if (groupMemberMapper.countByGroupId(groupId) == 1) {
            deleteGroupCascade(groupId);
            return;
        }
        if (successorUserId == null) throw new BusinessException(GroupErrorCode.SUCCESSOR_REQUIRED);
        if (successorUserId.equals(userId)
                || !groupMemberMapper.existsByGroupIdAndUserId(groupId, successorUserId)) {
            throw new BusinessException(GroupErrorCode.INVALID_SUCCESSOR);
        }
        group.setOwnerId(successorUserId);
        groupMapper.update(group);
        groupMemberMapper.updateRole(groupId, successorUserId, GroupMember.ROLE_OWNER);
        notifications.deleteByGroupIdAndToUserId(groupId, userId);
        groupMemberMapper.deleteByGroupIdAndUserId(groupId, userId);
        fileCleanup.deleteAfterCommit(java.util.Collections.singletonList(membership.getProfileImageUrlOverride()));
    }

    private void deleteGroupCascade(Long groupId) {
        notifications.deleteByGroupId(groupId);
        List<String> keys = new ArrayList<>();
        keys.addAll(groupMapper.findSubmissionMediaKeysByGroupId(groupId));
        keys.addAll(groupMapper.findCommentImageKeysByGroupId(groupId));
        keys.addAll(groupMapper.findGroupProfileImageKeysByGroupId(groupId));
        fileCleanup.deleteAfterCommit(keys);
        groupMapper.deleteCommentMentionsByGroupId(groupId);
        groupMapper.deleteCommentsByGroupId(groupId);
        groupMapper.deleteReactionsByGroupId(groupId);
        groupMapper.deleteSubmissionGuessesByGroupId(groupId);
        groupMapper.deleteAiReviewsByGroupId(groupId);
        groupMapper.deleteSubmissionsByGroupId(groupId);
        groupMapper.deletePokesByGroupId(groupId);
        groupMapper.deleteBanditAppliedByGroupId(groupId);
        groupMapper.deleteBanditStatsByGroupId(groupId);
        groupMapper.deleteMissionsByGroupId(groupId);
        slotMapper.deleteByGroupId(groupId);
        groupMapper.deleteInsightsByGroupId(groupId);
        groupMemberMapper.deleteByGroupId(groupId);
        groupMapper.deleteById(groupId);
    }

    private int clampSize(int size) {
        if (size <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

}
