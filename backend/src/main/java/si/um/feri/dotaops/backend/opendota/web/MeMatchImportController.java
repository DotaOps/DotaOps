package si.um.feri.dotaops.backend.opendota.web;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.common.api.ApiResponse;
import si.um.feri.dotaops.backend.common.security.ClientIpAddressResolver;
import si.um.feri.dotaops.backend.opendota.service.RecentMatchImportService;

/** The signed-in player's own match imports (plan section 3.2). */
@RestController
@RequestMapping("/api/me/match-imports")
public class MeMatchImportController {

    private final RecentMatchImportService recentMatchImportService;
    private final ClientIpAddressResolver clientIpAddressResolver;

    public MeMatchImportController(
            RecentMatchImportService recentMatchImportService,
            ClientIpAddressResolver clientIpAddressResolver
    ) {
        this.recentMatchImportService = recentMatchImportService;
        this.clientIpAddressResolver = clientIpAddressResolver;
    }

    @PostMapping("/recent")
    @ResponseStatus(HttpStatus.ACCEPTED)
    ApiResponse<RecentMatchImportResponse> importRecent(HttpServletRequest servletRequest) {
        return ApiResponse.of(recentMatchImportService.importRecent(clientIpAddressResolver.resolve(servletRequest)));
    }

    @PostMapping("/history")
    ApiResponse<MatchHistoryImportResponse> importHistory(HttpServletRequest servletRequest) {
        return ApiResponse.of(recentMatchImportService.importHistory(clientIpAddressResolver.resolve(servletRequest)));
    }

    @GetMapping
    ApiResponse<List<OwnMatchImportResponse>> ownImports() {
        return ApiResponse.of(recentMatchImportService.ownImports());
    }
}
