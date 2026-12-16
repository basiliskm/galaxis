package gr.aueb.cf.galaxis.model;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

// Η γλώσσα των email (λίστα LANGUAGE, V36). Το API μιλά με τον κωδικό της οθόνης: el, en.
public enum Language {
    EL,
    EN;

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<Language> ofCode(String code) {
        return Arrays.stream(values()).filter(language -> language.code().equals(code)).findFirst();
    }
}
