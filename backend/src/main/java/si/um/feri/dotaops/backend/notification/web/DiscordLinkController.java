package si.um.feri.dotaops.backend.notification.web;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.common.api.ApiResponse;
import si.um.feri.dotaops.backend.notification.service.DiscordLinkService;

/**
 * The signed-in user's Discord link (#176): the account the DotaOps bot sends that user's notifications to. Every
 * route acts on the caller's own profile only.
 */
@RestController
@RequestMapping("/api/me/discord")
public class DiscordLinkController {

    private final DiscordLinkService discordLinkService;

    public DiscordLinkController(DiscordLinkService discordLinkService) {
        this.discordLinkService = discordLinkService;
    }

    @GetMapping
    ApiResponse<DiscordLinkStatusResponse> discordLink() {
        return ApiResponse.of(discordLinkService.status());
    }

    /** Starts a link: the answer is Discord's consent page, which returns the browser to the frontend. */
    @PostMapping("/link")
    ApiResponse<DiscordLinkStartResponse> startDiscordLink() {
        return ApiResponse.of(discordLinkService.start());
    }

    /** Finishes the link the caller started, with the code and state Discord returned. */
    @PostMapping("/link/complete")
    ApiResponse<DiscordLinkStatusResponse> completeDiscordLink(@Valid @RequestBody CompleteDiscordLinkRequest request) {
        return ApiResponse.of(discordLinkService.complete(request.code(), request.state()));
    }

    @DeleteMapping
    ApiResponse<DiscordLinkStatusResponse> unlinkDiscord() {
        return ApiResponse.of(discordLinkService.unlink());
    }
}
