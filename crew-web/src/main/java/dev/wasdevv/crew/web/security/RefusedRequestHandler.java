package dev.wasdevv.crew.web.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

public final class RefusedRequestHandler implements AccessDeniedHandler {

    private static final long MAX_UPLOAD_REQUEST = 10L * 1024 * 1024;
    private static final Pattern DOCUMENTS = Pattern.compile("/ventures/([0-9a-fA-F-]{36})/documents");

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException refused)
            throws IOException {
        if (response.isCommitted()) {
            return;
        }
        String context = request.getContextPath();
        Matcher documents = DOCUMENTS.matcher(request.getRequestURI().substring(context.length()));
        if (documents.matches() && request.getContentLengthLong() > MAX_UPLOAD_REQUEST) {
            response.sendRedirect(context + "/ventures/" + documents.group(1) + "/documents?too-large");
        } else if (refused instanceof CsrfException && !signedIn()) {
            response.sendRedirect(context + "/login?expired");
        } else {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }
    }

    private static boolean signedIn() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated();
    }
}
