package com.globalunderscore.gupay.webhook;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppEventRepository extends JpaRepository<AppEventEntity, UUID> {

    List<AppEventEntity> findBySubjectIdOrderByCreatedAt(UUID subjectId);
}
