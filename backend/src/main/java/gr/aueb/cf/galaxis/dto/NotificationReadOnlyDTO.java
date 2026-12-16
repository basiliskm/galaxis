package gr.aueb.cf.galaxis.dto;

import java.time.Instant;

// Μία ειδοποίηση. Το κείμενο το φτιάχνει η οθόνη από type + status, στη γλώσσα του χρήστη.
// candidate: μόνο στις ειδοποιήσεις της εταιρείας· interviewAt: μόνο όταν ορίστηκε συνέντευξη.
public record NotificationReadOnlyDTO(String uuid, String type, String status, String postingUuid, String postingTitle,
                                      ChatCompanyDTO company, String applicationUuid, ChatPersonDTO candidate,
                                      Instant interviewAt, Instant createdAt, boolean read) {
}
