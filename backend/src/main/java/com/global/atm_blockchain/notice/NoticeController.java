package com.global.atm_blockchain.notice;

import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.fraud.AlertController;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

/** The signed-in person's own notices. */
@RestController
@RequestMapping("/api/notices")
public class NoticeController {

    public record Page(List<Notices.Notice> notices, long unseen) {}

    private final Notices notices;

    public NoticeController(Notices notices) {
        this.notices = notices;
    }

    @GetMapping
    public Page list(Principal principal, @RequestParam(defaultValue = "0") int page,
                     @RequestParam(defaultValue = "20") int size) {
        return new Page(notices.of(principal.getName(), AlertController.pageNumber(page),
                AlertController.pageSize(size)), notices.unseen(principal.getName()));
    }

    @PostMapping("/{id}/read")
    public Map<String, Boolean> read(Principal principal, @PathVariable long id) {
        if (!notices.markRead(principal.getName(), id)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Notice not found");
        }
        return Map.of("read", true);
    }
}
