package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.authentication.MailTemplate;
import gr.aueb.cf.galaxis.core.ClockConfig;
import gr.aueb.cf.galaxis.dto.MailLanguage;
import gr.aueb.cf.galaxis.model.ApplicationStatus;
import gr.aueb.cf.galaxis.model.Message;
import gr.aueb.cf.galaxis.model.Notification;
import gr.aueb.cf.galaxis.model.NotificationType;
import gr.aueb.cf.galaxis.model.User;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Τα email του κέντρου ειδοποιήσεων και των συνομιλιών (V34, docs/02 §30), στη γλώσσα του παραλήπτη.
// Τα κείμενα των ειδοποιήσεων είναι τα ίδια με της οθόνης (notifications.* του frontend).
public record ActivityMail(String subject, String html, String text) {
    // Πόσες γραμμές χωράει ένα email· οι υπόλοιπες είναι ένα «και άλλες N».
    static final int MAX_ITEMS = 10;
    // Πόσοι χαρακτήρες από κάθε μήνυμα.
    static final int PREVIEW = 200;

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ClockConfig.ZONE);

    private static final Map<String, String> EL = Map.ofEntries(
            Map.entry("tagline", "Βρες τη θέση σου στο σύμπαν"),
            Map.entry("subjectOne", "GalAxis: %s"),
            Map.entry("subjectMany", "GalAxis: %d νέα για σένα"),
            Map.entry("headlineNotes", "Γεια σου %s, έχεις νέα"),
            Map.entry("introNotes", "Ενώ έλειπες, έγιναν τα παρακάτω στις αιτήσεις σου."),
            Map.entry("listNotes", "Τα νέα σου"),
            Map.entry("ctaNotes", "Δες τις ειδοποιήσεις"),
            Map.entry("more", "και άλλα %d"),
            Map.entry("subjectMessage", "Νέο μήνυμα από %s"),
            Map.entry("subjectMessages", "%d νέα μηνύματα από %s"),
            Map.entry("headlineMessages", "%s σού έγραψε"),
            Map.entry("introMessages", "Ενώ έλειπες, ήρθαν μηνύματα στη συνομιλία σας για την %s."),
            Map.entry("listMessages", "Αδιάβαστα μηνύματα"),
            Map.entry("ctaMessages", "Απάντησε"),
            Map.entry("file", "📎 Αρχείο: %s"),
            Map.entry("someone", "Ένας υποψήφιος"),
            Map.entry("why", "Λαμβάνεις αυτό το email επειδή ήταν αδιάβαστο 5 λεπτά μετά και δεν ήσουν στο GalAxis. "
                    + "Για άλλη συνομιλία έρχεται ξεχωριστό email, και για την ίδια ξανά μόνο αφού τη διαβάσεις."),
            Map.entry("whyNotes", "Λαμβάνεις αυτό το email επειδή ήταν αδιάβαστα 5 λεπτά μετά και δεν ήσουν στο GalAxis."),
            Map.entry("settingsLink", "Σταμάτα αυτά τα email από τον λογαριασμό σου."),
            Map.entry("footer", "Είναι αυτόματο μήνυμα: μην απαντήσεις σε αυτό."),
            Map.entry("NEW_APPLICATION", "Ο/Η %1$s έκανε αίτηση για «%2$s»"),
            Map.entry("status", "Η αίτησή σου για «%2$s» άλλαξε κατάσταση"),
            Map.entry("SCREENING", "Η %3$s αξιολογεί την αίτησή σου για «%2$s»"),
            Map.entry("INTERVIEW", "Συνέντευξη για «%2$s» στην %3$s, στις %4$s"),
            Map.entry("OFFERED", "Η %3$s σού έκανε πρόταση για «%2$s»"),
            Map.entry("REJECTED", "Η %3$s δεν προχώρησε την αίτησή σου για «%2$s»"),
            Map.entry("HIRED", "Ο/Η %1$s δέχτηκε την πρόταση για «%2$s»"),
            Map.entry("DECLINED", "Ο/Η %1$s αρνήθηκε την πρόταση για «%2$s»"),
            Map.entry("WITHDRAWN", "Ο/Η %1$s απέσυρε την αίτηση για «%2$s»"),
            Map.entry("filled", "Καλύφθηκαν όλες οι θέσεις της «%2$s»· η αγγελία έκλεισε"),
            Map.entry("filledCandidate", "Η θέση «%2$s» στην %3$s καλύφθηκε, οπότε η αίτησή σου έκλεισε"));

    private static final Map<String, String> EN = Map.ofEntries(
            Map.entry("tagline", "Find Your Career Universe"),
            Map.entry("subjectOne", "GalAxis: %s"),
            Map.entry("subjectMany", "GalAxis: %d updates for you"),
            Map.entry("headlineNotes", "Hi %s, there is news"),
            Map.entry("introNotes", "While you were away, this happened to your applications."),
            Map.entry("listNotes", "What is new"),
            Map.entry("ctaNotes", "See the notifications"),
            Map.entry("more", "and %d more"),
            Map.entry("subjectMessage", "New message from %s"),
            Map.entry("subjectMessages", "%d new messages from %s"),
            Map.entry("headlineMessages", "%s wrote to you"),
            Map.entry("introMessages", "While you were away, messages arrived in your conversation about %s."),
            Map.entry("listMessages", "Unread messages"),
            Map.entry("ctaMessages", "Reply"),
            Map.entry("file", "📎 File: %s"),
            Map.entry("someone", "A candidate"),
            Map.entry("why", "You receive this email because it was still unread 5 minutes later and you were not on "
                    + "GalAxis. Another conversation gets its own email; this one gets another only after you read it."),
            Map.entry("whyNotes", "You receive this email because these were still unread 5 minutes later and you were "
                    + "not on GalAxis."),
            Map.entry("settingsLink", "Stop these emails from your account."),
            Map.entry("footer", "It is an automatic message: please do not reply."),
            Map.entry("NEW_APPLICATION", "%1$s applied for «%2$s»"),
            Map.entry("status", "Your application for «%2$s» changed status"),
            Map.entry("SCREENING", "%3$s is reviewing your application for «%2$s»"),
            Map.entry("INTERVIEW", "Interview for «%2$s» at %3$s on %4$s"),
            Map.entry("OFFERED", "%3$s made you an offer for «%2$s»"),
            Map.entry("REJECTED", "%3$s did not go ahead with your application for «%2$s»"),
            Map.entry("HIRED", "%1$s accepted the offer for «%2$s»"),
            Map.entry("DECLINED", "%1$s declined the offer for «%2$s»"),
            Map.entry("WITHDRAWN", "%1$s withdrew the application for «%2$s»"),
            Map.entry("filled", "Every opening of «%2$s» is filled; the job posting closed"),
            Map.entry("filledCandidate", "«%2$s» at %3$s was filled, so your application closed"));

    /** Οι ειδοποιήσεις που έπεσαν μαζί, σε ένα email. */
    public static ActivityMail notifications(User to, List<Notification> notifications, String frontendUrl, int year) {
        Map<String, String> words = words(to);
        String base = base(frontendUrl);
        List<String> lines = notifications.stream().map(n -> line(n, words)).toList();
        String subject = lines.size() == 1
                ? words.get("subjectOne").formatted(lines.getFirst())
                : words.get("subjectMany").formatted(lines.size());
        return build(to, words, subject, words.get("headlineNotes").formatted(to.getFirstname()),
                words.get("introNotes"), words.get("listNotes"), lines, words.get("ctaNotes"),
                base + "/notifications", words.get("whyNotes"), base, year);
    }

    /** Τα αδιάβαστα μηνύματα μιας συνομιλίας, σε ένα email. */
    public static ActivityMail messages(User to, User from, String companyName, List<Message> unread,
                                        String conversationUuid, String frontendUrl, int year) {
        Map<String, String> words = words(to);
        String base = base(frontendUrl);
        String name = from.getFullName();
        List<String> lines = unread.stream().map(m -> preview(m, words)).toList();
        String subject = unread.size() == 1
                ? words.get("subjectMessage").formatted(name)
                : words.get("subjectMessages").formatted(unread.size(), name);
        return build(to, words, subject, words.get("headlineMessages").formatted(name),
                words.get("introMessages").formatted(companyName), words.get("listMessages"), lines,
                words.get("ctaMessages"), base + "/messages/" + conversationUuid, words.get("why"), base, year);
    }

    // Το ίδιο κείμενο με το text() του NotificationCenterService.
    static String line(Notification n, Map<String, String> words) {
        String name = n.getApplication() == null || n.getApplication().getCandidate().getFullName() == null
                ? words.get("someone") : n.getApplication().getCandidate().getFullName();
        String job = n.getPosting().getTitle();
        String company = n.getPosting().getCompany().getName();
        String date = n.getInterview() == null ? "" : WHEN.format(n.getInterview().getScheduledAt());
        String key;
        if (n.getType() == NotificationType.NEW_APPLICATION) {
            key = "NEW_APPLICATION";
        } else if (n.getType() == NotificationType.POSTING_FILLED) {
            key = n.getApplication() == null ? "filled" : "filledCandidate";
        } else {
            ApplicationStatus status = n.getStatus();
            key = status != null && words.containsKey(status.name()) ? status.name() : "status";
        }
        return words.get(key).formatted(name, job, company, date);
    }

    private static String preview(Message message, Map<String, String> words) {
        if (message.getBody() == null || message.getBody().isBlank()) {
            return words.get("file").formatted(message.getFileName());
        }
        String body = message.getBody().strip();
        return body.length() <= PREVIEW ? body : body.substring(0, PREVIEW) + "…";
    }

    private static ActivityMail build(User to, Map<String, String> words, String subject, String headline,
                                      String intro, String listTitle, List<String> lines, String cta, String ctaUrl,
                                      String why, String base, int year) {
        List<String> shown = new ArrayList<>(lines.subList(0, Math.min(lines.size(), MAX_ITEMS)));
        if (lines.size() > MAX_ITEMS) {
            shown.add(words.get("more").formatted(lines.size() - MAX_ITEMS));
        }
        StringBuilder items = new StringBuilder();
        for (String line : shown) {
            items.append("""
                                <tr>
                                  <td width="24" valign="top" style="padding:0 0 12px;font-size:14px;color:#5b77ff;">&#10022;</td>
                                  <td valign="top" style="padding:0 0 12px;font-size:15px;line-height:1.55;color:#161c52;white-space:pre-line;">%s</td>
                                </tr>
                    """.formatted(MailTemplate.escape(line)));
        }
        Map<String, String> values = new HashMap<>();
        values.put("lang", isGreek(to) ? "el" : "en");
        values.put("subject", MailTemplate.escape(subject));
        values.put("preheader", MailTemplate.escape(lines.isEmpty() ? intro : lines.getFirst()));
        values.put("headline", MailTemplate.escape(headline));
        values.put("tagline", MailTemplate.escape(words.get("tagline")));
        values.put("intro", MailTemplate.escape(intro));
        values.put("listTitle", MailTemplate.escape(listTitle));
        values.put("items", items.toString());
        values.put("cta", MailTemplate.escape(cta));
        values.put("ctaUrl", MailTemplate.escape(ctaUrl));
        values.put("why", MailTemplate.escape(why));
        values.put("settingsLink", MailTemplate.escape(words.get("settingsLink")));
        values.put("settingsUrl", MailTemplate.escape(base + "/account"));
        values.put("footer", MailTemplate.escape(words.get("footer")));
        values.put("year", String.valueOf(year));

        List<String> text = new ArrayList<>(List.of(headline, "", intro, ""));
        shown.forEach(line -> text.add("* " + line));
        text.addAll(List.of("", cta + ": " + ctaUrl, "", why, words.get("settingsLink") + " " + base + "/account", "",
                words.get("footer"), "GalAxis · " + words.get("tagline"), ""));
        return new ActivityMail(subject, MailTemplate.page("mail/activity.html", values), String.join("\n", text));
    }

    private static Map<String, String> words(User to) {
        return isGreek(to) ? EL : EN;
    }

    private static boolean isGreek(User to) {
        return MailLanguage.GREEK.equals(to.getLanguage());
    }

    private static String base(String frontendUrl) {
        return frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    }
}
