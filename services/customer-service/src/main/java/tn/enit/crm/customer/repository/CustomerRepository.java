package tn.enit.crm.customer.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import tn.enit.crm.customer.domain.Customer;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /**
     * Recherche plein texte simple sur le nom, la ville et le secteur.
     *
     * @param pattern motif LIKE déjà en minuscules, jamais null ({@code "%"} = tout) : un paramètre
     *                null dans {@code LOWER(?)} est typé {@code bytea} par PostgreSQL (erreur SQL)
     */
    @Query("""
            SELECT c FROM Customer c
            WHERE (LOWER(c.name) LIKE :pattern
                   OR LOWER(c.city) LIKE :pattern
                   OR LOWER(c.industry) LIKE :pattern)
              AND (:ownerId IS NULL OR c.ownerId = :ownerId)
            """)
    Page<Customer> search(String pattern, Long ownerId, Pageable pageable);
}
