package tn.enit.crm.customer.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.crm.customer.domain.Contact;

public interface ContactRepository extends JpaRepository<Contact, Long> {

    List<Contact> findByCustomerIdOrderByLastNameAsc(Long customerId);
}
