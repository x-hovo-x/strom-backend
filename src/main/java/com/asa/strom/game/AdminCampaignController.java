package com.asa.strom.game;

import com.asa.strom.game.domain.CampaignPublication;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignContentResponse;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignPreviewRequest;
import com.asa.strom.game.dto.CampaignPublicationDtos.CampaignPreviewResponse;
import com.asa.strom.game.dto.CampaignPublicationDtos.PublishCampaignRequest;
import com.asa.strom.security.AuthenticatedUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/campaign")
@PreAuthorize("hasRole('ADMIN')")
public class AdminCampaignController {
    private final CampaignPublicationService publication;

    public AdminCampaignController(CampaignPublicationService publication) {
        this.publication = publication;
    }

    @GetMapping
    public CampaignContentResponse read() {
        CampaignPublication current = publication.current();
        return current == null ? CampaignContentResponse.empty() : CampaignContentResponse.from(current);
    }

    @PutMapping
    public CampaignContentResponse publish(@RequestBody PublishCampaignRequest request,
                                           @AuthenticationPrincipal AuthenticatedUser administrator) {
        if (administrator == null || administrator.roles() == null || !administrator.roles().contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "ADMIN_ROLE_REQUIRED");
        }
        CampaignPublication updated = publication.publish(request, administrator.username());
        return CampaignContentResponse.from(updated);
    }

    @PostMapping("/preview")
    public CampaignPreviewResponse preview(@RequestBody CampaignPreviewRequest request,
                                           @AuthenticationPrincipal AuthenticatedUser administrator) {
        if (administrator == null || administrator.roles() == null || !administrator.roles().contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "ADMIN_ROLE_REQUIRED");
        }
        return publication.preview(request);
    }
}