package com.signsage.backend.repository;

import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface DocumentRepository extends JpaRepository<Document, Long> {

    List<Document> findByOwnerOrderByCreatedAtDesc(User owner);

    Page<Document> findByOwner(User owner, Pageable pageable);

    List<Document> findByOwnerAndSeeded(User owner, boolean seeded);

    Optional<Document> findByOwnerAndId(User owner, Long id);

    @Query("SELECT d FROM Document d WHERE d.owner = :owner AND (d.id = :rootId OR d.originalDocumentId = :rootId) ORDER BY d.versionNumber ASC")
    List<Document> findVersionsByOwnerAndRoot(@Param("owner") User owner, @Param("rootId") Long rootId);

    long countByOwner(User owner);

    long countByOwnerAndStatus(User owner, DocumentStatus status);

    List<Document> findByOwnerAndStatus(User owner, DocumentStatus status);

    List<Document> findByOwnerAndStatusAndFinalizedAtBetween(User owner,
                                                              DocumentStatus status,
                                                              LocalDateTime start,
                                                              LocalDateTime end);

    @Query("SELECT d FROM Document d WHERE d.owner = :owner AND d.status = :status AND COALESCE(d.finalizedAt, d.createdAt) BETWEEN :start AND :end")
    List<Document> findCompletedByOwnerAndDateRange(@Param("owner") User owner,
                                                     @Param("status") DocumentStatus status,
                                                     @Param("start") LocalDateTime start,
                                                     @Param("end") LocalDateTime end);
}
