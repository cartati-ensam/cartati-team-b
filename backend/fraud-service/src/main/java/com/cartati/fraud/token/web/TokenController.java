package com.cartati.fraud.token.web;

import com.cartati.fraud.token.dto.*;
import com.cartati.fraud.token.service.TokenResolveService;
import com.cartati.fraud.token.service.TokenService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/tokens")
public class TokenController {

    private final TokenService tokens;
    private final TokenResolveService resolver;

    public TokenController(TokenService tokens, TokenResolveService resolver) {
        this.tokens = tokens;
        this.resolver = resolver;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TokenCreateResponse create(@Valid @RequestBody TokenCreateRequest request) {
        return tokens.create(request);
    }

    /** Appelé par le switch uniquement. Seule réponse qui contient le vrai numéro. */
    @PostMapping("/resolve")
    public TokenResolveResponse resolve(@Valid @RequestBody TokenResolveRequest request) {
        return resolver.resolve(request);
    }

    @PostMapping("/{token}/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable String token) {
        tokens.revoke(token);
    }
}
