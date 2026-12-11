package com.trustdesk.eval;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvalRunRepository extends JpaRepository<EvalRun, String> {

    List<EvalRun> findTop20ByOrderByStartedAtDesc();

    boolean existsByStatus(String status);
}
