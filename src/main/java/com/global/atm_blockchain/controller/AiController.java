package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.assistant.AssistantService;
import com.global.atm_blockchain.assistant.Language;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

@RestController
@RequestMapping("/api/ai")
public class AiController {

    private static final int MAX_MESSAGE = 1000;

    public record ChatRequest(String message, String language) {}

    private final AssistantService assistant;
    private final UserRepository users;

    public AiController(AssistantService assistant, UserRepository users) {
        this.assistant = assistant;
        this.users = users;
    }

    @PostMapping("/chat")
    public AssistantService.Reply chat(Principal principal, @RequestBody ChatRequest request) {
        if (request.message() == null || request.message().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "message is required");
        }
        if (request.message().length() > MAX_MESSAGE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "message is too long");
        }
        User user = users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        return assistant.respond(user, request.message().strip(), Language.of(request.language()));
    }
}
