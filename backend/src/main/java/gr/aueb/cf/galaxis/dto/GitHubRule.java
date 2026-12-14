package gr.aueb.cf.galaxis.dto;

// Οι κανόνες του GitHub για το username (docs/02 §24). Κενό = δεν δόθηκε· η οθόνη μετατρέπει
// και ολόκληρο το https://github.com/... σε σκέτο username πριν το στείλει.
public final class GitHubRule {
    public static final int MAX_LENGTH = 39;
    public static final String REGEX = "^(?:[A-Za-z0-9](?:-?[A-Za-z0-9])*)?$";
    public static final String MESSAGE = "a GitHub username: up to 39 letters a-z, digits and single hyphens";

    private GitHubRule() {
    }
}
