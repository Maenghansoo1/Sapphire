package com.sapphire.hawe.group.service;

import com.sapphire.hawe.global.exception.BusinessException;
import com.sapphire.hawe.global.storage.FileStorage;
import com.sapphire.hawe.global.ratelimit.AttemptLimiter;
import com.sapphire.hawe.group.dao.GroupMapper;
import com.sapphire.hawe.group.dao.GroupMemberMapper;
import com.sapphire.hawe.group.dao.GroupMemberPreviewRow;
import com.sapphire.hawe.group.domain.Group;
import com.sapphire.hawe.group.dto.InvitePreviewResponse;
import com.sapphire.hawe.group.dto.InviteCodeResponse;
import com.sapphire.hawe.group.dto.MemberProfileResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;


@Service
public class InviteService {
    private final GroupMapper groupMapper;
    private final GroupMemberMapper groupMemberMapper;
    private final String inviteBaseUrl;
    private final FileStorage storage;
    private final AttemptLimiter inviteLimiter;
    private final GroupAccessGuard guard;

    public InviteService(GroupMapper groupMapper, GroupMemberMapper groupMemberMapper,
            @Value("${hawe.invite.base-url:https://hawe.app/invite}") String inviteBaseUrl,
            FileStorage storage, AttemptLimiter inviteLimiter, GroupAccessGuard guard) {
        this.groupMapper = groupMapper;
        this.groupMemberMapper = groupMemberMapper;
        this.inviteBaseUrl = inviteBaseUrl.replaceAll("/+$", "");
        this.storage = storage;
        this.inviteLimiter = inviteLimiter;
        this.guard = guard;
    }

    @Transactional
    public InviteCodeResponse reissueInviteCode(Long userId, Long groupId) {
        Group group = guard.requireGroupForUpdate(groupId);
        guard.requireMember(groupId, userId);
        guard.requireOwner(group, userId);
        for (int attempt = 0; attempt < 5; attempt++) {
            String code = InviteCodeGenerator.generate();
            if (code.equals(group.getInviteCode())) continue;
            try {
                groupMapper.updateInviteCode(groupId, code);
                return new InviteCodeResponse(code, inviteBaseUrl + "/" + code);
            } catch (DuplicateKeyException e) {
                if (attempt == 4) throw e;
            }
        }
        throw new IllegalStateException("Unable to create a unique invite code");
    }

    public InvitePreviewResponse previewInvite(Long userId, String rawCode) {
        Group group = findJoinableGroup(userId, rawCode, false);
        List<MemberProfileResponse> members = memberProfiles(group.getId());
        return new InvitePreviewResponse(group.getId(), group.getName(), group.getRelationType(),
                members.size(), group.maxMembers(), members);
    }

    public Group findJoinableGroup(Long userId, String rawCode, boolean lock) {
        Group group = findInviteGroup(userId, rawCode, lock);
        checkJoinable(group, userId);
        return group;
    }

    private Group findInviteGroup(Long userId, String rawCode, boolean lock) {
        inviteLimiter.check(userId);
        try {
            String code = InviteCodeGenerator.normalize(rawCode);
            if (code == null) throw new BusinessException(GroupErrorCode.INVITE_NOT_FOUND);
            Group group = lock ? groupMapper.findByInviteCodeForUpdate(code) : groupMapper.findByInviteCode(code);
            if (group == null) throw new BusinessException(GroupErrorCode.INVITE_NOT_FOUND);
            return group;
        } catch (BusinessException error) {
            if (error.errorCode() == GroupErrorCode.INVITE_NOT_FOUND) inviteLimiter.recordFailure(userId);
            throw error;
        }
    }

    private void checkJoinable(Group group, Long userId) {
        if (groupMemberMapper.existsByGroupIdAndUserId(group.getId(), userId)) {
            throw new BusinessException(GroupErrorCode.ALREADY_MEMBER);
        }
        if (groupMemberMapper.countByGroupId(group.getId()) >= group.maxMembers()) {
            throw new BusinessException(GroupErrorCode.GROUP_FULL);
        }
    }

    private List<MemberProfileResponse> memberProfiles(Long groupId) {
        return groupMapper.findMemberPreviewsByGroupIds(List.of(groupId)).stream()
                .map(this::toMemberProfile).toList();
    }

    private MemberProfileResponse toMemberProfile(GroupMemberPreviewRow row) {
        return new MemberProfileResponse(row.getUserId(), row.getNickname(), row.getCharacterKey(),
                row.getProfileImageUrl() == null ? null : storage.publicUrl(row.getProfileImageUrl()));
    }

}
