package com.trustdesk.eval;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvalCaseRepository extends JpaRepository<EvalCase, String> {

    List<EvalCase> findAllByOrderByCaseIdAsc();
}
