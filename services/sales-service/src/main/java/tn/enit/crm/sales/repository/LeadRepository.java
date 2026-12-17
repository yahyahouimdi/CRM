package tn.enit.crm.sales.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.crm.sales.domain.Lead;
import tn.enit.crm.sales.domain.LeadStatus;

public interface LeadRepository extends JpaRepository<Lead, Long> {

    List<Lead> findByStatusOrderByCreatedAtDesc(LeadStatus status);

    List<Lead> findAllByOrderByCreatedAtDesc();
}
