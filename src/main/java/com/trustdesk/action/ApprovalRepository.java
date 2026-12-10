package com.trustdesk.action;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalRepository extends JpaRepository<Approval, String> {

    Optional<Approval> findByActionId(String actionId);
}
