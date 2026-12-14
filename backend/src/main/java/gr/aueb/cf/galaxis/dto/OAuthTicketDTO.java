package gr.aueb.cf.galaxis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record OAuthTicketDTO(@NotBlank @Size(max = 100) String ticket) {
}
