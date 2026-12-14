package gr.aueb.cf.galaxis.dto;

/**
 * Άγνωστο email: η οθόνη εγγραφής ανοίγει με αυτά τα στοιχεία, και στέλνει το identityToken στη θέση
 * του κωδικού του email. Το όνομα μπορεί να λείπει (το GitHub δεν το ζητά). Μέσω GitHub έρχεται και
 * το username του, για το πεδίο GitHub της φόρμας.
 */
public record OAuthSignupDTO(String identityToken, String provider, String email, String firstname,
                             String lastname, String githubUsername) {
}
