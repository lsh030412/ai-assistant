package com.project.assistant.document;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface DocumentRepository extends JpaRepository<Document, Long>, JpaSpecificationExecutor<Document> {

	List<Document> findByStatusIn(Collection<DocumentStatus> statuses);

	boolean existsByExternalId(String externalId);

}
