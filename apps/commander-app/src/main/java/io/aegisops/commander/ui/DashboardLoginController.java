package io.aegisops.commander.ui;

import io.aegisops.commander.demo.DemoTokenIssuer;
import org.slf4j.Logger;
import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * POST /ui/login : lets the dashboard (index.html) sign in. Shield is the only module that issues tokens
 * (POST /api/v1/auth/login, M2); this endpoint passes the username and password on to it and returns its answer
 * as is: the token, or shield's 401 problem. Commander then checks that token on every call, like every app (core-ws).
 * <p>
 * Same origin as the page, so the browser needs no CORS on shield. Nothing is stored here.
 * In the offline demo (shield simulated), {@link DemoTokenIssuer} signs the token instead, when it is switched on.
 */
@RestController
class DashboardLoginController {

    private static final Logger log = LoggerFactory.getLogger(DashboardLoginController.class);

    record Credentials(String username, String password) {
    }

    private final RestClient shield;
    private final DemoTokenIssuer demo;          // null unless aegis.demo.local-login=true

    DashboardLoginController(@Value("${aegis.dashboard.shield-url:http://localhost:8082}") String shieldUrl,
                             ObjectProvider<DemoTokenIssuer> demo) {
        this.shield = RestClient.builder().baseUrl(shieldUrl).build();
        this.demo = demo.getIfAvailable();
    }

    @PostMapping(path = "/ui/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> login(@RequestBody Credentials credentials) {
        if (demo != null) {
            return demo.issue(credentials.username(), credentials.password())
                    .map(token -> ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                            .body("{\"token\":\"" + token + "\",\"tokenType\":\"Bearer\",\"roles\":[\"SRE\"]}"))
                    .orElseGet(() -> ResponseEntity.status(401).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                            .body("{\"type\":\"about:blank\",\"title\":\"Bad credentials\",\"status\":401,"
                                    + "\"detail\":\"Demo sign-in: user sre.demo and the configured password\"}"));
        }
        try {
            return shield.post().uri("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(credentials)
                    .exchange((request, response) -> ResponseEntity.status(response.getStatusCode())
                            .contentType(response.getHeaders().getContentType() == null
                                    ? MediaType.APPLICATION_JSON : response.getHeaders().getContentType())
                            .body(new String(response.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
        } catch (RestClientException e) {
            log.warn("Dashboard login: shield-app unreachable: {}", e.getMessage());
            return ResponseEntity.status(HttpStatusCode.valueOf(503)).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body("{\"type\":\"about:blank\",\"title\":\"Shield unreachable\",\"status\":503,"
                            + "\"detail\":\"shield-app issues the tokens and cannot be reached\"}");
        }
    }
}
