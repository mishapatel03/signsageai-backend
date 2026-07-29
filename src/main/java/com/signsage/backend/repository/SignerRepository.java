package com.signsage.backend.repository;

import com.signsage.backend.entity.Document;
import com.signsage.backend.entity.DocumentStatus;
import com.signsage.backend.entity.Signer;
import com.signsage.backend.entity.SignerStatus;
import com.signsage.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SignerRepository extends JpaRepository<Signer, Long> {

    List<Signer> findByDocumentOrderByCreatedAtAsc(Document document);

    List<Signer> findByDocumentAndStatus(Document document, SignerStatus status);

    Optional<Signer> findByDocumentAndId(Document document, Long id);

    Optional<Signer> findBySigningToken(String signingToken);

    List<Signer> findByDocumentOwner(User owner);

    List<Signer> findByDocumentOwnerAndDocumentStatusNot(User owner, DocumentStatus status);
}
