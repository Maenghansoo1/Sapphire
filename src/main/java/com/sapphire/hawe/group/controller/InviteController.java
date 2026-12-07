package com.sapphire.hawe.group.controller;

import com.sapphire.hawe.group.dto.InvitePreviewResponse;
import com.sapphire.hawe.group.service.InviteService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/invites")
public class InviteController {
    private final InviteService inviteService;

    public InviteController(InviteService inviteService) {
        this.inviteService = inviteService;
    }

    @GetMapping("/{code}")
    public InvitePreviewResponse preview(@AuthenticationPrincipal Long userId, @PathVariable String code) {
        return inviteService.previewInvite(userId, code);
    }
}
