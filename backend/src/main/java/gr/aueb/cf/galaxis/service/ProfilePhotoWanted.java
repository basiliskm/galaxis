package gr.aueb.cf.galaxis.service;

import java.util.UUID;

// Νέος λογαριασμός: μετά το commit ψάχνουμε φωτογραφία.
public record ProfilePhotoWanted(UUID userUuid, String email, String providerPictureUrl) {
    @Override
    public String toString() {
        return "ProfilePhotoWanted[userUuid=" + userUuid + "]";
    }
}
