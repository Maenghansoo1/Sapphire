package com.sapphire.hawe.group.service;

import com.sapphire.hawe.global.exception.BusinessException;
import com.sapphire.hawe.group.dao.GroupMapper;
import com.sapphire.hawe.group.dao.GroupMemberMapper;
import com.sapphire.hawe.group.domain.Group;
import com.sapphire.hawe.group.domain.GroupMember;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupAccessGuardTests {
    private final GroupMapper groups = mock(GroupMapper.class);
    private final GroupMemberMapper members = mock(GroupMemberMapper.class);
    private final GroupAccessGuard guard = new GroupAccessGuard(groups, members);

    @Test void requireGroupFindsOrRejects() {
        Group group = new Group();
        when(groups.findById(1L)).thenReturn(group);
        assertSame(group, guard.requireGroup(1L));
        assertCode(GroupErrorCode.GROUP_NOT_FOUND, () -> guard.requireGroup(2L));
    }

    @Test void requireGroupForUpdateUsesLockingLookup() {
        Group group = new Group();
        when(groups.findByIdForUpdate(1L)).thenReturn(group);
        assertSame(group, guard.requireGroupForUpdate(1L));
        assertCode(GroupErrorCode.GROUP_NOT_FOUND, () -> guard.requireGroupForUpdate(2L));
        verify(groups, never()).findById(any());
    }

    @Test void requireMemberUsesExistenceCheck() {
        when(members.existsByGroupIdAndUserId(1L, 2L)).thenReturn(true);
        assertDoesNotThrow(() -> guard.requireMember(1L, 2L));
        assertCode(GroupErrorCode.NOT_GROUP_MEMBER, () -> guard.requireMember(1L, 3L));
    }

    @Test void requireGroupAndMemberPreservesLookupOrder() {
        assertCode(GroupErrorCode.GROUP_NOT_FOUND, () -> guard.requireGroupAndMember(1L, 2L));
        verify(members, never()).existsByGroupIdAndUserId(1L, 2L);
        Group group = new Group();
        when(groups.findById(1L)).thenReturn(group);
        assertCode(GroupErrorCode.NOT_GROUP_MEMBER, () -> guard.requireGroupAndMember(1L, 2L));
        when(members.existsByGroupIdAndUserId(1L, 2L)).thenReturn(true);
        clearInvocations(groups, members);
        assertSame(group, guard.requireGroupAndMember(1L, 2L));
        var order = inOrder(groups, members);
        order.verify(groups).findById(1L);
        order.verify(members).existsByGroupIdAndUserId(1L, 2L);
    }

    @Test void requireMembershipReturnsRowOrRejects() {
        GroupMember member = new GroupMember();
        when(members.findByGroupIdAndUserId(1L, 2L)).thenReturn(member);
        assertSame(member, guard.requireMembership(1L, 2L));
        assertCode(GroupErrorCode.NOT_GROUP_MEMBER, () -> guard.requireMembership(1L, 3L));
    }

    @Test void requireOwnerChecksExistingGroup() {
        Group group = new Group();
        group.setOwnerId(2L);
        assertDoesNotThrow(() -> guard.requireOwner(group, 2L));
        assertCode(GroupErrorCode.NOT_GROUP_OWNER, () -> guard.requireOwner(group, 3L));
    }

    private void assertCode(GroupErrorCode expected, Runnable call) {
        assertEquals(expected, assertThrows(BusinessException.class, call::run).errorCode());
    }
}
