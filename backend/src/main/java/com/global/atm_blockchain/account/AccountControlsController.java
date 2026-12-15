package com.global.atm_blockchain.account;

import com.global.atm_blockchain.auth.ApprovalController;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.config.properties.ControlsProperties;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.Instant;

/** Freezing and unfreezing the signed-in user's own payments. Who it is comes from the token only. */
@RestController
@RequestMapping("/api/account")
public class AccountControlsController {

    public record State(boolean frozen, Instant frozenAt) {}

    private final AccountControls controls;
    private final UserRepository users;
    private final ControlsProperties switches;

    public AccountControlsController(AccountControls controls, UserRepository users, ControlsProperties switches) {
        this.controls = controls;
        this.users = users;
        this.switches = switches;
    }

    @GetMapping("/controls")
    public State state(Principal principal) {
        return state(currentUser(principal));
    }

    @PostMapping("/freeze")
    public State freeze(Principal principal) {
        ControlsProperties.requireOn(switches.freeze());
        User user = currentUser(principal);
        controls.freeze(user);
        return state(user);
    }

    @PostMapping("/unfreeze")
    public State unfreeze(Principal principal,
                          @RequestHeader(value = ApprovalController.HEADER, required = false) String approval) {
        User user = currentUser(principal);
        controls.unfreeze(user, approval);
        return state(user);
    }

    private State state(User user) {
        AccountControls.Controls current = controls.of(user.getId());
        return new State(current.frozen(), current.frozenAt());
    }

    private User currentUser(Principal principal) {
        return users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }
}
