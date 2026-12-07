package com.sapphire.hawe.group.service;

import com.sapphire.hawe.global.exception.BusinessException;
import com.sapphire.hawe.group.dao.GroupMapper;
import com.sapphire.hawe.group.dao.GroupMemberMapper;
import com.sapphire.hawe.group.domain.Group;
import com.sapphire.hawe.group.domain.GroupMember;
import org.springframework.stereotype.Component;

@Component
public class GroupAccessGuard {
    private final GroupMapper groups;
    private final GroupMemberMapper members;

    public GroupAccessGuard(GroupMapper groups, GroupMemberMapper members) {
        this.groups = groups;
        this.members = members;
    }

    public Group requireGroup(Long groupId) {
        Group group = groups.findById(groupId);
        if (group == null) throw new BusinessException(GroupErrorCode.GROUP_NOT_FOUND);
        return group;
    }

    public Group requireGroupForUpdate(Long groupId) {
        Group group = groups.findByIdForUpdate(groupId);
        if (group == null) throw new BusinessException(GroupErrorCode.GROUP_NOT_FOUND);
        return group;
    }

    public void requireMember(Long groupId, Long userId) {
        if (!members.existsByGroupIdAndUserId(groupId, userId))
            throw new BusinessException(GroupErrorCode.NOT_GROUP_MEMBER);
    }

    public Group requireGroupAndMember(Long groupId, Long userId) {
        Group group = requireGroup(groupId);
        requireMember(groupId, userId);
        return group;
    }

    public GroupMember requireMembership(Long groupId, Long userId) {
        GroupMember member = members.findByGroupIdAndUserId(groupId, userId);
        if (member == null) throw new BusinessException(GroupErrorCode.NOT_GROUP_MEMBER);
        return member;
    }

    public void requireOwner(Group group, Long userId) {
        if (!group.getOwnerId().equals(userId))
            throw new BusinessException(GroupErrorCode.NOT_GROUP_OWNER);
    }
}
