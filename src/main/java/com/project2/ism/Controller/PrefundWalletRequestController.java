package com.project2.ism.Controller;

import com.project2.ism.Service.AdminServices.AdminPermissionCheck;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.project2.ism.DTO.PrefundWalletRequestDTO;
import com.project2.ism.Enum.RequestStatus;
import com.project2.ism.Enum.RequestedType;
import com.project2.ism.Model.PrefundWalletRequest;
import com.project2.ism.Service.PrefundWalletRequestService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/prefund")
public class PrefundWalletRequestController {

    static final String PERMISSION = "Prefund Authorization";

    private final PrefundWalletRequestService prefundWalletRequestService;
    private final AdminPermissionCheck permissions;

    public PrefundWalletRequestController(PrefundWalletRequestService prefundWalletRequestService,
                                          AdminPermissionCheck permissions) {
        this.prefundWalletRequestService = prefundWalletRequestService;
        this.permissions = permissions;
    }

    /** Reading the requests and approving them is for whoever holds the permission; approving credits a wallet. */
    private void requirePermission() {
        if (!permissions.allows(PERMISSION)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have the " + PERMISSION + " permission.");
        }
    }

    @PostMapping(
            value = "/request",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<?> raisePrefundRequest(
            @ModelAttribute @Valid PrefundWalletRequestDTO dto
    ) {

        PrefundWalletRequest response =
                prefundWalletRequestService.raisePrefundRequest(dto);

        return ResponseEntity.ok(response);
    }

    @GetMapping
    public Page<PrefundWalletRequest> getRequests(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String requestedType,
            @RequestParam(required = false) String depositDate,
            @RequestParam int page,
            @RequestParam int size
    ) {
        requirePermission();

        RequestStatus requestStatus = null;
        RequestedType reqType = null;
        LocalDate parsedDate = null;

        if (status != null && !status.equalsIgnoreCase("ALL")) {
            requestStatus = RequestStatus.valueOf(status.toUpperCase());
        }

        if (requestedType != null && !requestedType.equalsIgnoreCase("ALL")) {
            reqType = RequestedType.valueOf(requestedType.toUpperCase());
        }

        if (depositDate != null && !depositDate.isBlank()) {
            parsedDate = LocalDate.parse(depositDate);
        }

        return prefundWalletRequestService.getRequests(
                requestStatus,
                reqType,
                parsedDate,
                page,
                size
        );
    }

    // Get by id
    @GetMapping("/{id}")
    public PrefundWalletRequest getById(@PathVariable Long id) {
        requirePermission();
        return prefundWalletRequestService.getById(id);
    }

    @PutMapping("/{id}/action")
    public ResponseEntity<String> updatePrefundStatus(
            @PathVariable Long id,
            @RequestParam RequestStatus action
    ) {
        requirePermission();
        prefundWalletRequestService.processPrefundAction(id, action);
        return ResponseEntity.ok("Prefund request " + action + " successfully");
    }

}
