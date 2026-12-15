package gr.aueb.cf.galaxis.dto;

// fullName κενό = διαγραμμένος λογαριασμός· avatar κενό = ο αστροναύτης του uuid.
public record ChatPersonDTO(String uuid, String fullName, String avatar) {
}
