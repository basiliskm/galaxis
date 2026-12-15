package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.model.IdentityProvider;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Optional;

// Η επιστροφή από το Google / GitHub: ο browser πάει στην οθόνη /oauth με το εισιτήριο ή το λάθος στο
// fragment (#…), που δεν φτάνει ποτέ σε server ούτε γράφεται σε logs.
@Component
@Slf4j
public class OAuthRedirects implements AuthenticationSuccessHandler, AuthenticationFailureHandler {
    private final OAuthLoginService loginService;
    private final String frontendUrl;

    public OAuthRedirects(OAuthLoginService loginService, @Value("${app.frontend-url}") String frontendUrl) {
        this.loginService = loginService;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        endSession(request);
        Optional<String> ticket = authentication instanceof OAuth2AuthenticationToken token
                ? IdentityProvider.ofRegistrationId(token.getAuthorizedClientRegistrationId())
                        .map(provider -> ProviderProfile.of(provider, token.getPrincipal()))
                        .flatMap(loginService::resolve)
                : Optional.empty();
        response.sendRedirect(frontendUrl + "/oauth#" + ticket.map(value -> "ticket=" + value).orElse("error=email"));
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        endSession(request);
        log.warn("Login with a provider failed: {}", exception.getMessage());
        response.sendRedirect(frontendUrl + "/oauth#error=failed" + retryWith(request));
    }

    // Ο πάροχος της επιστροφής, ώστε η οθόνη να προσφέρει «Δοκίμασε ξανά» με τον ίδιο.
    private static String retryWith(HttpServletRequest request) {
        String path = request.getRequestURI();
        String prefix = OAuthProviders.CALLBACK_BASE + "/";
        int start = path.indexOf(prefix);
        return start < 0 ? "" : IdentityProvider.ofRegistrationId(path.substring(start + prefix.length()))
                .map(provider -> "&provider=" + provider.registrationId())
                .orElse("");
    }

    // Το session χρειάστηκε μόνο για το state του OAuth, ανάμεσα στο κουμπί και την επιστροφή.
    private static void endSession(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}
