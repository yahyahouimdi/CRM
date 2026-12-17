package tn.enit.crm.customer.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;
import tn.enit.crm.customer.domain.Contact;
import tn.enit.crm.customer.domain.Customer;

/** DTO de l'API customer-service. */
public final class CustomerDtos {

    private static final String PHONE = "^[+0-9 .()-]{6,20}$";

    private CustomerDtos() {
    }

    public record CustomerRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 100) String industry,
            @Size(max = 200) String website,
            @Email String email,
            @Pattern(regexp = PHONE, message = "numéro de téléphone invalide") String phone,
            @Size(max = 255) String address,
            @Size(max = 100) String city,
            @Size(max = 100) String country,
            Long ownerId) { }

    public record CustomerResponse(Long id, String name, String industry, String website, String email,
                                   String phone, String address, String city, String country, Long ownerId,
                                   int contactCount, Instant createdAt, Instant updatedAt) {

        public static CustomerResponse from(Customer c) {
            return new CustomerResponse(c.getId(), c.getName(), c.getIndustry(), c.getWebsite(), c.getEmail(),
                    c.getPhone(), c.getAddress(), c.getCity(), c.getCountry(), c.getOwnerId(),
                    c.getContacts().size(), c.getCreatedAt(), c.getUpdatedAt());
        }
    }

    public record ContactRequest(
            @NotBlank @Size(max = 100) String firstName,
            @NotBlank @Size(max = 100) String lastName,
            @Email String email,
            @Pattern(regexp = PHONE, message = "numéro de téléphone invalide") String phone,
            @Size(max = 100) String jobTitle) { }

    public record ContactResponse(Long id, Long customerId, String firstName, String lastName, String email,
                                  String phone, String jobTitle) {

        public static ContactResponse from(Contact c) {
            return new ContactResponse(c.getId(), c.getCustomer().getId(), c.getFirstName(), c.getLastName(),
                    c.getEmail(), c.getPhone(), c.getJobTitle());
        }
    }

    /** Page de résultats : format stable, indépendant de la sérialisation interne de Spring Data. */
    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

        public static <T> PageResponse<T> of(Page<T> p) {
            return new PageResponse<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(),
                    p.getTotalPages());
        }
    }
}
