package tn.enit.crm.sales.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import tn.enit.crm.sales.domain.Opportunity;
import tn.enit.crm.sales.domain.Stage;

public interface OpportunityRepository extends JpaRepository<Opportunity, Long> {

    @Query("""
            SELECT o FROM Opportunity o
            WHERE (:stage IS NULL OR o.stage = :stage)
              AND (:ownerId IS NULL OR o.ownerId = :ownerId)
              AND (:customerId IS NULL OR o.customerId = :customerId)
            ORDER BY o.updatedAt DESC
            """)
    List<Opportunity> search(Stage stage, Long ownerId, Long customerId);

    List<Opportunity> findByCustomerId(Long customerId);
}
