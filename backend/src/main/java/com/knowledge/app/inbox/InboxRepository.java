package com.knowledge.app.inbox;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface InboxRepository extends JpaRepository<InboxItem, Long> {
    List<InboxItem> findByStatusOrderByIdDesc(InboxStatus status);

    Optional<InboxItem> findByClientId(UUID clientId);
}
