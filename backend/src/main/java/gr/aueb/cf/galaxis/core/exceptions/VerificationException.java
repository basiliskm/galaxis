package gr.aueb.cf.galaxis.core.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class VerificationException extends AppGenericException {
    public enum Reason {
        CODE_INVALID("VERIFICATION_CODE_INVALID", HttpStatus.BAD_REQUEST, "Wrong code."),
        BLOCKED("VERIFICATION_BLOCKED", HttpStatus.BAD_REQUEST, "Too many wrong codes. Ask for a new code."),
        EXPIRED("VERIFICATION_EXPIRED", HttpStatus.BAD_REQUEST, "The code has expired. Ask for a new code."),
        TOKEN_INVALID("VERIFICATION_TOKEN_INVALID", HttpStatus.BAD_REQUEST,
                "The email confirmation has expired or was already used. Start again."),
        OAUTH_TICKET_INVALID("OAUTH_TICKET_INVALID", HttpStatus.BAD_REQUEST,
                "The login with Google or GitHub has expired or was already used. Try again."),
        TOO_MANY_REQUESTS("VERIFICATION_TOO_MANY_REQUESTS", HttpStatus.TOO_MANY_REQUESTS,
                "Too many codes for this email. Wait a little and try again.");

        private final String code;
        private final HttpStatus status;
        private final String message;

        Reason(String code, HttpStatus status, String message) {
            this.code = code;
            this.status = status;
            this.message = message;
        }
    }

    private final Reason reason;

    public VerificationException(Reason reason) {
        super(reason.code, reason.message);
        this.reason = reason;
    }

    public HttpStatus getStatus() {
        return reason.status;
    }
}
