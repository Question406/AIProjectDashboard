package dev.aiboard.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

@Component
public class MetadataEditingAccess {

    private static final Set<String> LOOPBACK =
            Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1", "[::1]", "[0:0:0:0:0:0:0:1]");

    private final boolean localEditing;

    public MetadataEditingAccess(@Value("${board.web.metadata-editing:false}") boolean enabled,
                                 @Value("${board.cloud.enabled:false}") boolean cloud,
                                 @Value("${server.address:127.0.0.1}") String bindAddress) {
        localEditing = enabled && !cloud && (LOOPBACK.contains(bindAddress) || "localhost".equals(bindAddress));
    }

    public boolean available(HttpServletRequest request) {
        String host = request.getServerName().toLowerCase(Locale.ROOT);
        return localEditing && LOOPBACK.contains(request.getRemoteAddr())
                && (LOOPBACK.contains(host) || "localhost".equals(host));
    }

    public void requireSameOrigin(HttpServletRequest request) {
        if (!available(request)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        URI url = URI.create(request.getRequestURL().toString());
        String origin = url.getScheme() + "://" + url.getRawAuthority();
        if (!origin.equals(request.getHeader("Origin"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
