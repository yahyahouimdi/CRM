package tn.enit.crm.customer.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import tn.enit.crm.customer.domain.Customer;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /** Recherche plein texte simple sur le nom, la ville et le secteur. */
    @Query("""
            SELECT c FROM Customer c
            WHERE (:q IS NULL OR LOWER(c.name) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(c.city) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(c.industry) LIKE LOWER(CONCAT('%', :q, '%')))
              AND (:ownerId IS NULL OR c.ownerId = :ownerId)
            """)
    Page<Customer> search(String q, Long ownerId, Pageable pageable);
}
