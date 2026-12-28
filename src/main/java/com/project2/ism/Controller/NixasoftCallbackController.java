package com.project2.ism.Controller;

import com.project2.ism.Service.Nixasoft.NixasoftPayoutStatusService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Called by Nixasoft, not by a logged-in user. The callback is not signed, so nothing in it is believed: it only
 * names a payout, and that payout's status is then asked from Nixasoft.
 */
@RestController
@RequestMapping("/nixasoft")
public class NixasoftCallbackController {

    private static final Logger log = LoggerFactory.getLogger(NixasoftCallbackController.class);

    /** Our references: MER or FRA and a number. Anything else is not ours. */
    private static final Pattern REFERENCE = Pattern.compile("(MER|FRA)\\d{1,18}");

    private final NixasoftPayoutStatusService statusService;

    public NixasoftCallbackController(NixasoftPayoutStatusService statusService) {
        this.statusService = statusService;
    }

    @PostMapping(value = "/callback", consumes = {MediaType.ALL_VALUE})
    public ResponseEntity<Object> callback(@RequestBody(required = false) Map<String, Object> jsonBody,
                                           @RequestParam(required = false) Map<String, String> formParams) {
        Object value = jsonBody != null && !jsonBody.isEmpty() ? jsonBody.get("requestId")
                : formParams != null ? formParams.get("requestId") : null;
        String reference = value == null ? "" : value.toString().trim();

        if (REFERENCE.matcher(reference).matches()) {
            log.info("Nixasoft callback received | ref={}", reference);
            statusService.checkSoon(reference);
        } else {
            log.warn("Nixasoft callback without a reference of ours");
        }
        return ResponseEntity.ok(Map.of("success", true));
    }
}
