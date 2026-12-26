package dev.wasdevv.crew.web.view;

import java.net.URI;
import java.net.URISyntaxException;

public final class SafeLinks {

    private SafeLinks() {}

    public static String httpOrNull(String location) {
        if (location == null) {
            return null;
        }
        try {
            URI uri = new URI(location.strip());
            boolean web = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            return web && uri.getHost() != null && uri.getRawUserInfo() == null ? uri.toASCIIString() : null;
        } catch (URISyntaxException invalid) {
            return null;
        }
    }
}
