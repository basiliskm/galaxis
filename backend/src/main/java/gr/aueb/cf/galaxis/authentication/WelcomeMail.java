package gr.aueb.cf.galaxis.authentication;

import gr.aueb.cf.galaxis.dto.MailLanguage;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public record WelcomeMail(String subject, String html, String text) {
    private static final Map<String, String> EL = Map.ofEntries(
            Map.entry("subject", "Καλώς ήρθες στο GalAxis, %s!"),
            Map.entry("preheader", "Ο λογαριασμός σου είναι έτοιμος. Οι πρώτες θέσεις σε περιμένουν."),
            Map.entry("tagline", "Βρες τη θέση σου στο σύμπαν"),
            Map.entry("headline", "Καλώς ήρθες σε τροχιά, %s!"),
            Map.entry("intro", "Ο λογαριασμός σου δημιουργήθηκε. Από σήμερα έχεις μπροστά σου όλες τις θέσεις "
                    + "για developers, από junior ως senior."),
            Map.entry("cardTitle", "Κάρτα πληρώματος"),
            Map.entry("usernameLabel", "Όνομα χρήστη"),
            Map.entry("specialtyLabel", "Ειδικότητα"),
            Map.entry("specialtiesLabel", "Ειδικότητες"),
            Map.entry("sinceLabel", "Στο πλήρωμα από"),
            Map.entry("stepsTitle", "Τα πρώτα σου βήματα"),
            Map.entry("step1Title", "Εξερεύνησε τις αγγελίες"),
            Map.entry("step1Text", "Ψάξε με θέση, εταιρεία ή πόλη, και διάλεξε κατηγορίες από τις κάρτες της αρχικής."),
            Map.entry("step2Title", "Κάνε αίτηση με το βιογραφικό σου"),
            Map.entry("step2Text", "Ανέβασε το βιογραφικό σου σε PDF και στείλε την αίτηση με ένα κλικ."),
            Map.entry("step3Title", "Παρακολούθησε την πορεία σου"),
            Map.entry("step3Text", "Στις «Οι αιτήσεις μου» βλέπεις σε ποιο στάδιο είναι κάθε αίτηση: έλεγχος, "
                    + "συνεντεύξεις, πρόταση."),
            Map.entry("cta", "Ξεκίνα την εξερεύνηση"),
            Map.entry("notYou", "Δεν έκανες εσύ αυτή την εγγραφή; Άλλαξε αμέσως τον κωδικό πρόσβασης από το"),
            Map.entry("notYouLink", "«Ξέχασες τον κωδικό;»"),
            Map.entry("footer", "Έλαβες αυτό το email επειδή δημιουργήθηκε λογαριασμός στο GalAxis με αυτή τη "
                    + "διεύθυνση. Είναι αυτόματο μήνυμα: μην απαντήσεις σε αυτό."));

    private static final Map<String, String> EN = Map.ofEntries(
            Map.entry("subject", "Welcome to GalAxis, %s!"),
            Map.entry("preheader", "Your account is ready. The first jobs are waiting for you."),
            Map.entry("tagline", "Find Your Career Universe"),
            Map.entry("headline", "Welcome to orbit, %s!"),
            Map.entry("intro", "Your account has been created. From today every developer job is in front of you, "
                    + "from junior to senior."),
            Map.entry("cardTitle", "Crew card"),
            Map.entry("usernameLabel", "Username"),
            Map.entry("specialtyLabel", "Specialty"),
            Map.entry("specialtiesLabel", "Specialties"),
            Map.entry("sinceLabel", "Crew member since"),
            Map.entry("stepsTitle", "Your first steps"),
            Map.entry("step1Title", "Explore the jobs"),
            Map.entry("step1Text", "Search by position, company or city, and pick categories from the cards on the "
                    + "home page."),
            Map.entry("step2Title", "Apply with your CV"),
            Map.entry("step2Text", "Upload your CV as a PDF and send your application in one click."),
            Map.entry("step3Title", "Follow your progress"),
            Map.entry("step3Text", "In \"My applications\" you see the stage of each application: screening, "
                    + "interviews, offer."),
            Map.entry("cta", "Start exploring"),
            Map.entry("notYou", "Didn't sign up yourself? Change the password right away with"),
            Map.entry("notYouLink", "\"Forgot your password?\""),
            Map.entry("footer", "You received this email because a GalAxis account was created with this address. "
                    + "It is an automatic message: please do not reply."));

    private static final Locale GREEK = Locale.forLanguageTag("el");
    private static final DateTimeFormatter EL_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", GREEK);
    private static final DateTimeFormatter EN_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    public static WelcomeMail of(CandidateRegistered event, String frontendUrl, LocalDate today) {
        boolean greek = MailLanguage.GREEK.equals(event.language());
        Map<String, String> words = greek ? EL : EN;
        String base = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
        String since = today.format(greek ? EL_DATE : EN_DATE);
        String subject = words.get("subject").formatted(event.firstname());
        String headline = words.get("headline").formatted(event.firstname());
        // Οι ειδικότητες είναι προαιρετικές: χωρίς αυτές, μια παύλα.
        String specialty = event.specialties().isEmpty() ? "—" : String.join(", ", event.specialties());
        String specialtyLabel = words.get(event.specialties().size() == 1 ? "specialtyLabel" : "specialtiesLabel");

        Map<String, String> values = new HashMap<>();
        words.forEach((key, value) -> values.put(key, escape(value)));
        values.put("subject", escape(subject));
        values.put("headline", escape(headline));
        values.put("lang", greek ? "el" : "en");
        values.put("username", escape(event.username()));
        values.put("specialty", escape(specialty));
        values.put("specialtyLabel", escape(specialtyLabel));
        values.put("since", escape(since));
        values.put("ctaUrl", escape(base + "/jobs"));
        values.put("resetUrl", escape(base + "/forgot-password"));
        values.put("year", String.valueOf(today.getYear()));

        String text = String.join("\n",
                headline,
                "",
                words.get("intro"),
                "",
                words.get("cardTitle").toUpperCase(greek ? GREEK : Locale.ENGLISH),
                "  " + words.get("usernameLabel") + ": " + event.username(),
                "  " + specialtyLabel + ": " + specialty,
                "  " + words.get("sinceLabel") + ": " + since,
                "",
                words.get("stepsTitle"),
                "  1. " + words.get("step1Title") + ". " + words.get("step1Text"),
                "  2. " + words.get("step2Title") + ". " + words.get("step2Text"),
                "  3. " + words.get("step3Title") + ". " + words.get("step3Text"),
                "",
                words.get("cta") + ": " + base + "/jobs",
                "",
                words.get("notYou") + " " + words.get("notYouLink") + ": " + base + "/forgot-password",
                "",
                words.get("footer"),
                "GalAxis · " + words.get("tagline"),
                "");

        return new WelcomeMail(subject, MailTemplate.page("mail/welcome.html", values), text);
    }

    private static String escape(String value) {
        return MailTemplate.escape(value);
    }
}
